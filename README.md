# Лабораторная работа 4. Управление доступом (Spring Security, RBAC, PostgreSQL 18, Flyway)

**ФИО:** Коробов Алексей Андреевич  
**Группа:** Б9124-02.03.01мо  
**Предметная область:** Платформа облачного гейминга (Cloud Gaming Platform)

### Выполненные задания
1. **Задание 1:** Базовый HTTP-сервис облачного гейминга на чистом Java HTTP Server.
2. **Задание 2:** Миграция на Spring Boot, REST API, валидация и юнит-тесты без Spring-контекста.
3. **Задание 3:** Персистентность в PostgreSQL 18, Spring Data JPA, Flyway-миграции, транзакции и устранение N+1.
4. **Задание 4:** Аутентификация, регистрация, роли (`USER`, `ADMIN`), изоляция ресурсов и конкурентный доступ.

---

## 1. Стек технологий

* **Язык:** Java 21
* **Фреймворк:** Spring Boot 3.3.5 (Spring Web, Spring Security 6.3, Spring Data JPA, Bean Validation)
* **СУБД:** PostgreSQL 18 (`postgres:18-alpine` в Docker Compose и Testcontainers)
* **Миграции БД:** Flyway (`flyway-core`, `flyway-database-postgresql`)
* **Хеширование паролей:** BCrypt (`BCryptPasswordEncoder`)
* **Тестирование:** JUnit 5, Spring Boot Test (`@SpringBootTest`, `MockMvc`), Spring Security Test, Testcontainers (`postgres:18-alpine`), In-Memory Proxy Repositories
* **Сборщик:** Maven 3.9+

---

## 2. Архитектура безопасности и матрица доступа

Используется **stateless** конфигурация Spring Security (`SessionCreationPolicy.STATELESS`) с аутентификацией **HTTP Basic** (`Authorization: Basic ...`). Уникальный идентификатор для входа — `email` (нормализуется в нижний регистр `LOWER(TRIM(email))`, защищён от двоеточий/пробелов и ограничен уникальным индексом `uq_users_email_lower` в PostgreSQL).

Ответы API формируются через явные **Response DTO** (`UserResponse`, `GameResponse`, `GamingSessionResponse`, `PlatformStatsResponse`), поэтому внутренние поля сущностей (включая `passwordHash`) никогда не попадают в JSON.

### Матрица прав доступа

| Эндпоинт | Анонимный | `USER` | `ADMIN` |
|---|---|---|---|
| `GET /ping` | `200` | `200` | `200` |
| `POST /auth/register` | `201` (всегда `USER` / `BASIC`) | `201` | `201` |
| `GET /auth/me`, `PUT /auth/password` | `401` | Свой аккаунт | Свой аккаунт |
| `GET /games`, `GET /games/{id}` | `401` | `200` | `200` |
| `POST /games`, `PUT /games/{id}`, `DELETE /games/{id}`, `POST /games/{id}/maintenance` | `401` | `403` | `200`/`201`/`204` |
| `POST /sessions` | `401` | Только для себя (`403` за чужой `userId`) | Для себя или указанного `userId` |
| `GET /sessions`, `GET /sessions/detailed` | `401` | Только свои сессии (`403` за чужой `?userId`) | Все сессии (с фильтрами) |
| `GET/PUT/DELETE /sessions/{id}`, `POST /sessions/{id}/pause\|resume\|terminate` | `401` | Только свои сессии (`403` на чужие) | Любые сессии |
| `GET /users`, `POST /users`, `PATCH /users/{id}/subscription`, `PATCH /users/{id}/role`, `PUT /users/{id}/password` | `401` | `403` | Полное управление (с защитой последнего `ADMIN`) |
| `GET /users/{id}`, `DELETE /users/{id}` | `401` | Только свой профиль (`403` на чужой) | Любой пользователь (нельзя удалить последнего `ADMIN`) |
| `PUT /users/{id}` | `401` | Только имя и email своего профиля (`403` при попытке сменить `subscriptionTier`) | Полное редактирование |
| `GET /admin/stats` | `401` | `403` | `200` (сводка платформы) |

При отказе (`401 Unauthorized` / `403 Forbidden`) возвращается единый JSON `ErrorResponse`, а состояние базы данных остаётся полностью неизменным. Проверка прав выполняется на двух уровнях: `SecurityFilterChain` + `@PreAuthorize` на HTTP-слое и проверки владения/ролей внутри сервисов.

---

## 3. Миграции БД и сохранность ранее накопленных данных

Управление схемой выполняется исключительно через Flyway (`spring.jpa.hibernate.ddl-auto=validate`, `spring.jpa.open-in-view=false`):

1. **`V1__create_tables.sql`** — создание таблиц `users`, `games`, `gaming_sessions` с внешними ключами и ограничениями уникальности.
2. **`V2__add_notes_to_gaming_sessions.sql`** — добавление колонки `notes` в `gaming_sessions`.
3. **`V3__add_auth_and_roles_to_users.sql`** — безопасная эволюция схемы под модель доступа с сохранением всех ранее накопленных данных:
   - добавляет колонки `password_hash` (nullable) и `role` (`NOT NULL DEFAULT 'USER'`) в `users`;
   - разрешает возможные коллизии регистра из V1 (например, если в старой БД одновременно существовали `Alice@example.com` и `alice@example.com`, более поздняя запись детерминированно переименовывается в `alice+legacy<id>@example.com`), после чего нормализует остальные адреса в `LOWER(TRIM(email))` и создаёт уникальный индекс `uq_users_email_lower`;
   - **не назначает единый общий пароль** ранее созданным пользователям: у мигрированных аккаунтов `password_hash = NULL` и вход заблокирован (`UserPrincipal.isEnabled() == false` → `401`), что исключает несанкционированный доступ к чужим историческим данным;
   - для активации мигрированной учётной записи администратор задаёт пользователю индивидуальный пароль через `PUT /users/{id}/password`, после чего пользователь входит под своими учётными данными и продолжает работу со всеми своими сохранёнными сессиями (а затем может сменить пароль самостоятельно через `PUT /auth/password`).

### Начальная учётная запись администратора
В миграциях и коде **нет фиксированных паролей**, а пароли **никогда не пишутся в логи**. Инициализация первого администратора выполняется компонентом `AdminBootstrapInitializer` при старте приложения (только если в БД ещё нет ни одного `ADMIN`):
- задаётся через переменные окружения `APP_ADMIN_EMAIL` (по умолчанию `admin@cloudgaming.local`), `APP_ADMIN_NAME` (`System Admin`) и обязательный `APP_ADMIN_PASSWORD`;
- если в БД нет администраторов и `APP_ADMIN_PASSWORD` не задан, приложение завершает запуск с явной ошибкой (`IllegalStateException`);
- если указанный `APP_ADMIN_EMAIL` уже принадлежит существующему обычному пользователю (например, после миграции с предыдущей версии), этот пользователь автоматически повышается до `Role.ADMIN` с сохранением его данных и сессий;
- при последующих перезапусках (когда в БД уже есть администратор) передавать `APP_ADMIN_PASSWORD` больше не требуется.

---

## 4. Многопоточность, транзакции и N+1

* **Конкурентная работа пользователей:**
  - `SecurityContext` полностью stateless;
  - пессимистические блокировки `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) на `User`, `Game`, `GamingSession` и на записях `ADMIN` (`ORDER BY u.id ASC` для исключения deadlock при защите последнего администратора);
  - уникальность `email` на уровне PostgreSQL (`UNIQUE` + `uq_users_email_lower`) с обработкой `DataIntegrityViolationException → 409 Conflict`.
* **Атомарный откат (`scheduleMaintenance`):** обновление слотов игры и завершение всех активных/приостановленных сессий выполняются в единой транзакции с полным откатом при сбое.
* **Отсутствие N+1:** все списки сессий (`GET /sessions`, `GET /sessions/detailed` для `ADMIN` и `USER`) используют `JOIN FETCH`, а фильтрация `GET /games?hasSlots=...` выполняется за 1 SQL-запрос (подтверждено подсчётом `PrepareStatementCount == 1` через Hibernate Statistics).

---

## 5. Тестирование

В проекте **62 теста**:
* **46 юнит-тестов без запуска Spring-контекста** (~0.2 с): `AuthServiceTest`, `AdminStatsServiceTest`, `UserServiceTest`, `GameServiceTest`, `GamingSessionServiceTest`.
* **16 интеграционных тестов на реальном PostgreSQL 18 (`@SpringBootTest` + Testcontainers `postgres:18-alpine`):**
  - тесты полностью изолированы от основной БД `docker-compose` (H2 удалён из проекта);
  - `DatabaseIntegrationTest` (5 тестов): связи/FK, защита целостности при удалении, откат транзакции при сбое, N+1 (`PrepareStatementCount == 1`), миграция старых данных `V1/V2 → V3` на PostgreSQL 18 с проверкой коллизии регистра (`Alice@example.com` + `alice@example.com`) и отсутствия общего пароля;
  - `SecurityApiIntegrationTest` (7 тестов): реальные HTTP Basic запросы (`401`/`403` с проверкой неизменности БД, изоляция Alice/Bob, права `ADMIN`, защита последнего администратора, активация мигрированного пользователя через `PUT /users/{id}/password`, валидация длины полей и запрет `:`, сценарии `AdminBootstrapInitializer`);
  - `ConcurrencyIntegrationTest` (4 теста): конкурентная регистрация одного email, гонка 10 пользователей за 2 слота игры, параллельные запуски сессий одного пользователя сверх лимита, параллельные запросы 6 пользователей без утечек контекста.

---

## 6. Инструкция по запуску и проверке

### Шаг 1. Запуск PostgreSQL 18 в Docker
```bash
docker compose up -d
```
БД поднимается на порту `5433` (данные сохраняются в volume `/var/lib/postgresql`).

### Шаг 2. Запуск приложения
При первом запуске укажите пароль для инициализации первого администратора:
```bash
APP_ADMIN_PASSWORD=AdminPass123! mvn spring-boot:run
```
Сервер доступен по адресу `http://localhost:8080`.

### Шаг 3. Запуск тестов
При запущенном Docker Testcontainers автоматически поднимет изолированный контейнер `postgres:18-alpine`:
```bash
mvn test
```

### Шаг 4. Прогон API-сценариев через `curl`
```bash
ADMIN_PASSWORD=AdminPass123! bash requests.sh
```
Скрипт проверяет все положительные и ошибочные сценарии от лица анонимного клиента, двух обычных пользователей (`Alice`, `Bob`) и `ADMIN` (`401`, `403` с проверкой неизменности данных, `400`, `404`, `409`, админский сброс пароля, техобслуживание и работу без N+1).
