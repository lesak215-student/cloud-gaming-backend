#!/usr/bin/env bash
set -u

BASE="${BASE_URL:-http://localhost:8080}"
ADMIN_EMAIL="${ADMIN_EMAIL:-admin@cloudgaming.local}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-}"
TS=$(date +%s)

if [ -z "$ADMIN_PASSWORD" ]; then
  echo "ERROR: укажите пароль администратора через переменную окружения ADMIN_PASSWORD."
  echo "Пример запуска приложения и скрипта:"
  echo "  APP_ADMIN_PASSWORD=AdminPass123! mvn spring-boot:run"
  echo "  ADMIN_PASSWORD=AdminPass123! bash requests.sh"
  exit 1
fi

ALICE_EMAIL="alice_${TS}@example.com"
ALICE_PASS="AlicePass123!"
ALICE_NEW_PASS="AliceNewPass456!"
BOB_EMAIL="bob_${TS}@example.com"
BOB_PASS="BobPass123!"

echo "================================================================="
echo "  ПРОВЕРКА API: ОБЛАЧНЫЙ ГЕЙМИНГ (ЛАБОРАТОРНАЯ РАБОТА 4 — RBAC)  "
echo "================================================================="

echo ""
echo "=== 1. ПУБЛИЧНЫЕ ЭНДПОИНТЫ И ОТКАЗ БЕЗ АУТЕНТИФИКАЦИИ (401) ==="
echo "--- GET /ping (200 OK, публичный) ---"
curl -s -i "$BASE/ping"
echo ""

echo "--- GET /games без учетных данных (ожидаем 401 Unauthorized) ---"
curl -s -i "$BASE/games"
echo ""

echo "--- GET /sessions без учетных данных (ожидаем 401 Unauthorized) ---"
curl -s -i "$BASE/sessions"
echo ""

echo "--- GET /users без учетных данных (ожидаем 401 Unauthorized) ---"
curl -s -i "$BASE/users"
echo ""

echo "--- GET /admin/stats без учетных данных (ожидаем 401 Unauthorized) ---"
curl -s -i "$BASE/admin/stats"
echo ""

echo ""
echo "=== 2. РЕГИСТРАЦИЯ ПОЛЬЗОВАТЕЛЕЙ, УНИКАЛЬНОСТЬ И ВАЛИДАЦИЯ ==="
echo "--- Регистрация обычного пользователя Alice (201 Created, BASIC/USER) ---"
ALICE_RESP=$(curl -s -X POST "$BASE/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Alice\",\"email\":\"${ALICE_EMAIL}\",\"password\":\"${ALICE_PASS}\"}")
echo "$ALICE_RESP"
ALICE_ID=$(echo "$ALICE_RESP" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)

echo "--- Регистрация обычного пользователя Bob (201 Created, BASIC/USER) ---"
BOB_RESP=$(curl -s -X POST "$BASE/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Bob\",\"email\":\"${BOB_EMAIL}\",\"password\":\"${BOB_PASS}\"}")
echo "$BOB_RESP"
BOB_ID=$(echo "$BOB_RESP" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)

echo "--- 409 Conflict: повторная регистрация email в другом регистре ---"
curl -s -i -X POST "$BASE/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Alice Clone\",\"email\":\"ALICE_${TS}@EXAMPLE.COM\",\"password\":\"OtherPass123!\"}"
echo ""

echo "--- 400 Bad Request: email с двоеточием (несовместим с HTTP Basic) ---"
curl -s -i -X POST "$BASE/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Bad Login\",\"email\":\"bad:user_${TS}@example.com\",\"password\":\"ValidPass123!\"}"
echo ""

echo "--- 400 Bad Request: слишком короткий пароль (< 6 символов) ---"
curl -s -i -X POST "$BASE/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Short Pass\",\"email\":\"short_${TS}@example.com\",\"password\":\"123\"}"
echo ""

echo "--- 401 Unauthorized: неверный пароль при входе ---"
curl -s -i -u "${ALICE_EMAIL}:WrongPassword!" "$BASE/auth/me"
echo ""

echo "--- 200 OK: проверка профиля текущего пользователя (GET /auth/me) ---"
curl -s -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/auth/me"
echo ""

echo "--- 204 No Content: смена пароля Alice (PUT /auth/password) ---"
curl -s -i -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/auth/password" \
  -H "Content-Type: application/json" \
  -d "{\"currentPassword\":\"${ALICE_PASS}\",\"newPassword\":\"${ALICE_NEW_PASS}\"}"
echo ""

echo "--- 401 Unauthorized: старый пароль Alice больше не действует ---"
curl -s -i -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/auth/me"
echo ""

echo "--- 200 OK: вход с новым паролем Alice ---"
curl -s -u "${ALICE_EMAIL}:${ALICE_NEW_PASS}" "$BASE/auth/me"
echo ""
ALICE_PASS="$ALICE_NEW_PASS"

echo ""
echo "=== 3. РОЛЕВОЙ ДОСТУП К КАТАЛОГУ ИГР (ADMIN vs USER) ==="
echo "--- 403 Forbidden: обычный пользователь Alice пытается создать игру ---"
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/games" \
  -H "Content-Type: application/json" \
  -d "{\"title\":\"UnauthorizedGame_${TS}\",\"genre\":\"RPG\",\"requiredTier\":\"BASIC\",\"maxSlots\":5}"
echo ""

echo "--- 201 Created: ADMIN создаёт базовую игру (CS2, 5 слотов) ---"
GAME1_RESP=$(curl -s -X POST -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/games" \
  -H "Content-Type: application/json" \
  -d "{\"title\":\"CS2_${TS}\",\"genre\":\"Shooter\",\"requiredTier\":\"BASIC\",\"maxSlots\":5}")
echo "$GAME1_RESP"
GAME1_ID=$(echo "$GAME1_RESP" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)

echo "--- 201 Created: ADMIN создаёт премиум-игру (Cyberpunk, 2 слота) ---"
GAME2_RESP=$(curl -s -X POST -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/games" \
  -H "Content-Type: application/json" \
  -d "{\"title\":\"Cyberpunk_${TS}\",\"genre\":\"RPG\",\"requiredTier\":\"PREMIUM\",\"maxSlots\":2}")
echo "$GAME2_RESP"
GAME2_ID=$(echo "$GAME2_RESP" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)

echo "--- 200 OK: обычный пользователь Alice читает каталог игр ---"
curl -s -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/games?hasSlots=true"
echo ""

echo "--- 403 Forbidden: обычный пользователь Alice пытается изменить игру ---"
curl -s -i -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/games/$GAME1_ID" \
  -H "Content-Type: application/json" \
  -d "{\"title\":\"Hacked_${TS}\",\"genre\":\"Shooter\",\"requiredTier\":\"BASIC\",\"maxSlots\":99}"
echo ""

echo "--- Проверка неизменности: слоты и название игры не изменились ---"
curl -s -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/games/$GAME1_ID"
echo ""

echo ""
echo "=== 4. УПРАВЛЕНИЕ ПОЛЬЗОВАТЕЛЯМИ, ПРОФИЛЯМИ И ТАРИФАМИ ==="
echo "--- 403 Forbidden: Alice пытается посмотреть список всех пользователей ---"
curl -s -i -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users"
echo ""

echo "--- 403 Forbidden: Alice пытается просмотреть профиль Bob ---"
curl -s -i -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users/$BOB_ID"
echo ""

echo "--- 403 Forbidden: Alice пытается повысить себе тариф до PREMIUM ---"
curl -s -i -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users/$ALICE_ID" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Alice\",\"email\":\"${ALICE_EMAIL}\",\"subscriptionTier\":\"PREMIUM\"}"
echo ""

echo "--- Проверка неизменности: тариф Alice остался BASIC ---"
curl -s -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users/$ALICE_ID"
echo ""

echo "--- 200 OK: Alice обновляет только имя своего профиля ---"
curl -s -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users/$ALICE_ID" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Alice Smith\",\"email\":\"${ALICE_EMAIL}\"}"
echo ""

echo "--- 200 OK: ADMIN повышает тариф Bob до PREMIUM (PATCH /users/{id}/subscription) ---"
curl -s -X PATCH -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/users/$BOB_ID/subscription" \
  -H "Content-Type: application/json" \
  -d '{"subscriptionTier":"PREMIUM"}'
echo ""

echo "--- 403 Forbidden: Alice пытается выдать себе роль ADMIN ---"
curl -s -i -X PATCH -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users/$ALICE_ID/role" \
  -H "Content-Type: application/json" \
  -d '{"role":"ADMIN"}'
echo ""

echo "--- 403 Forbidden: Alice пытается сбросить пароль Bob (PUT /users/{id}/password) ---"
curl -s -i -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/users/$BOB_ID/password" \
  -H "Content-Type: application/json" \
  -d '{"newPassword":"HackedBobPass123!"}'
echo ""

echo "--- 204 No Content: ADMIN задаёт новый индивидуальный пароль для Bob (PUT /users/{id}/password) ---"
BOB_NEW_PASS="BobAdminReset456!"
curl -s -i -X PUT -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/users/$BOB_ID/password" \
  -H "Content-Type: application/json" \
  -d "{\"newPassword\":\"${BOB_NEW_PASS}\"}"
echo ""

echo "--- 401 Unauthorized: старый пароль Bob больше не действует ---"
curl -s -i -u "${BOB_EMAIL}:${BOB_PASS}" "$BASE/auth/me"
echo ""

echo "--- 200 OK: Bob входит с новым индивидуальным паролем ---"
curl -s -u "${BOB_EMAIL}:${BOB_NEW_PASS}" "$BASE/auth/me"
echo ""
BOB_PASS="$BOB_NEW_PASS"

echo ""
echo "=== 5. ПРИНАДЛЕЖНОСТЬ СЕССИЙ И ИЗОЛЯЦИЯ ПОЛЬЗОВАТЕЛЕЙ ==="
echo "--- 201 Created: Alice запускает свою сессию в CS2 (1080p, userId берётся из токена) ---"
ALICE_SESS_RESP=$(curl -s -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions" \
  -H "Content-Type: application/json" \
  -d "{\"gameId\":$GAME1_ID,\"resolution\":1080}")
echo "$ALICE_SESS_RESP"
ALICE_SESS_ID=$(echo "$ALICE_SESS_RESP" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)

echo "--- 201 Created: Bob запускает свою сессию в премиум-игре Cyberpunk (2160p) ---"
BOB_SESS_RESP=$(curl -s -X POST -u "${BOB_EMAIL}:${BOB_PASS}" "$BASE/sessions" \
  -H "Content-Type: application/json" \
  -d "{\"gameId\":$GAME2_ID,\"resolution\":2160}")
echo "$BOB_SESS_RESP"
BOB_SESS_ID=$(echo "$BOB_SESS_RESP" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)

echo "--- 403 Forbidden: Alice пытается запустить сессию от имени Bob ---"
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions" \
  -H "Content-Type: application/json" \
  -d "{\"userId\":$BOB_ID,\"gameId\":$GAME1_ID,\"resolution\":1080}"
echo ""

echo "--- 200 OK: Alice видит только свои сессии (GET /sessions и GET /sessions/detailed) ---"
curl -s -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions"
echo ""
curl -s -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/detailed"
echo ""

echo "--- 403 Forbidden: Alice пытается запросить/изменить/остановить чужую сессию Bob ---"
curl -s -i -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$BOB_SESS_ID"
echo ""
curl -s -i -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$BOB_SESS_ID" \
  -H "Content-Type: application/json" \
  -d '{"resolution":720,"notes":"Unauthorized edit"}'
echo ""
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$BOB_SESS_ID/terminate"
echo ""

echo "--- Проверка неизменности: сессия Bob осталась ACTIVE, 2160p, notes=null ---"
curl -s -u "${BOB_EMAIL}:${BOB_PASS}" "$BASE/sessions/$BOB_SESS_ID"
echo ""

echo "--- 200 OK: Alice управляет своей сессией (pause -> resume -> update -> terminate) ---"
curl -s -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$ALICE_SESS_ID/pause"
echo ""
curl -s -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$ALICE_SESS_ID/resume"
echo ""
curl -s -X PUT -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$ALICE_SESS_ID" \
  -H "Content-Type: application/json" \
  -d '{"resolution":720,"notes":"Reduced resolution for lower ping"}'
echo ""
curl -s -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions/$ALICE_SESS_ID/terminate"
echo ""

echo ""
echo "=== 6. АДМИНИСТРАТИВНЫЕ ОПЕРАЦИИ, СТАТИСТИКА И ТЕХОБСЛУЖИВАНИЕ ==="
echo "--- 403 Forbidden: Alice не может просмотреть /admin/stats ---"
curl -s -i -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/admin/stats"
echo ""

echo "--- 200 OK: ADMIN получает статистику платформы (GET /admin/stats) ---"
curl -s -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/admin/stats"
echo ""

echo "--- 200 OK: ADMIN видит все сессии всех пользователей (GET /sessions/detailed) ---"
curl -s -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/sessions/detailed"
echo ""

echo "--- 403 Forbidden: Alice пытается перевести игру на ТО ---"
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/games/$GAME2_ID/maintenance" \
  -H "Content-Type: application/json" \
  -d '{"newMaxSlots":0,"reason":"Unauthorized maintenance"}'
echo ""

echo "--- 409 Conflict: ADMIN вызывает maintenance с newMaxSlots >= текущих (проверка бизнес-правила и неизменности данных) ---"
echo "(Примечание: реальный rollback транзакции при сбое записи проверяется в DatabaseIntegrationTest)"
curl -s -i -X POST -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/games/$GAME2_ID/maintenance" \
  -H "Content-Type: application/json" \
  -d '{"newMaxSlots":10,"reason":"Invalid slots increase"}'
echo ""

echo "--- Проверка неизменности: слоты игры остались 2, сессия Bob осталась ACTIVE ---"
curl -s -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/games/$GAME2_ID"
echo ""
curl -s -u "${BOB_EMAIL}:${BOB_PASS}" "$BASE/sessions/$BOB_SESS_ID"
echo ""

echo "--- 200 OK: ADMIN успешно переводит игру Cyberpunk на ТО (newMaxSlots=0) ---"
curl -s -X POST -u "${ADMIN_EMAIL}:${ADMIN_PASSWORD}" "$BASE/games/$GAME2_ID/maintenance" \
  -H "Content-Type: application/json" \
  -d '{"newMaxSlots":0,"reason":"Scheduled GPU cluster upgrade"}'
echo ""

echo "--- Проверка: сессия Bob автоматически завершена с причиной обслуживания ---"
curl -s -u "${BOB_EMAIL}:${BOB_PASS}" "$BASE/sessions/$BOB_SESS_ID"
echo ""

echo ""
echo "=== 7. БИЗНЕС-ПРАВИЛА И ВАЛИДАЦИЯ (400 / 404 / 409) ==="
echo "--- 409 Conflict: BASIC пользователь Alice не может запустить PREMIUM игру ---"
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions" \
  -H "Content-Type: application/json" \
  -d "{\"gameId\":$GAME2_ID,\"resolution\":1080}"
echo ""

echo "--- 409 Conflict: превышение максимального разрешения для BASIC (2160p > 1080p) ---"
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions" \
  -H "Content-Type: application/json" \
  -d "{\"gameId\":$GAME1_ID,\"resolution\":2160}"
echo ""

echo "--- 400 Bad Request: отрицательное разрешение ---"
curl -s -i -X POST -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/sessions" \
  -H "Content-Type: application/json" \
  -d "{\"gameId\":$GAME1_ID,\"resolution\":-100}"
echo ""

echo "--- 404 Not Found: несуществующая игра ---"
curl -s -i -u "${ALICE_EMAIL}:${ALICE_PASS}" "$BASE/games/999999"
echo ""

echo "================================================================="
echo "        ВСЕ СЦЕНАРИИ ПРОВЕРКИ ЛР4 УСПЕШНО ВЫПОЛНЕНЫ!             "
echo "================================================================="
