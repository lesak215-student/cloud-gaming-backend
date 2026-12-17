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
* **СУБД:** PostgreSQL 18 (`postgres:18-alpine` в Docker Compose)
* **Миграции БД:** Flyway (`flyway-core`, `flyway-database-postgresql`)
* **Хеширование паролей:** BCrypt (`BCryptPasswordEncoder`)
* **Тестирование:** JUnit 5, Spring Boot Test (`@SpringBootTest`, `MockMvc`), Spring Security Test, H2 (`MODE=PostgreSQL`), In-Memory Proxy Repositories
* **Сборщик:** Maven 3.9+

---

## 2. Архитектура безопасности и матрица доступа

Используется **stateless** конфигурация Spring Security (`SessionCreationPolicy.STATELESS`) с аутентификацией **HTTP Basic** (`Authorization: Basic ...`). Уникальный идентификатор для входа — `email` (нормализуется в нижний регистр `LOWER(TRIM(email))`, защищён от двоеточий/пробелов и ограничен на уровне БД).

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
| `GET /users`, `POST /users`, `PATCH /users/{id}/subscription`, `PATCH /users/{id}/role` | `401` | `403` | Полное управление (с защитой последнего `ADMIN`) |
| `GET /users/{id}`, `DELETE /users/{id}` | `401` | Только свой профиль (`403` на чужой) | Любой пользователь (нельзя удалить последнего `ADMIN`) |
| `PUT /users/{id}` | `401` | Только имя и email своего профиля (`403` при попытке сменить `subscriptionTier`) | Полное редактирование |
| `GET /admin/stats` | `401` | `403` | `200` (сводка платформы) |

При отказе (`401 Unauthorized` / `403 Forbidden`) возвращается единый JSON `ErrorResponse`, а состояние базы данных остаётся полностью неизменным. Проверка прав выполняется на двух уровнях: `SecurityFilterChain` + `@PreAuthorize` на HTTP-слое и проверки владения/ролей внутри сервисов.

---

## 3. Миграции БД и сохранность ранее накопленных данных

Управление схемой выполняется исключительно через Flyway (`spring.jpa.hibernate.ddl-auto=validate`, `spring.jpa.open-in-view=false`):

1. **`V1__create_tables.sql`** — создание таблиц `users`, `games`, `gaming_sessions` с внешними ключами и ограничениями уникальности.
2. **`V2__add_notes_to_gaming_sessions.sql`** — добавление колонки `notes` в `gaming_sessions`.
3. **`V3__add_auth_and_roles_to_users.sql`** — эволюция схемы под модель доступа с сохранением старых данных:
   - добавляет колонки `password_hash` и `role` в `users`;
   - нормализует существующие адреса `email` (`LOWER(TRIM(email))`);
   - заполняет для всех ранее созданных пользователей `role = 'USER'` и BCrypt-хеш временного пароля (`ChangeMe123!`), чтобы мигрированные аккаунты могли сразу войти, работать со своими историческими сессиями и сменить пароль через `PUT /auth/password`;
   - устанавливает `NOT NULL`, `CHECK (role IN ('USER', 'ADMIN'))` и `CHECK (email = LOWER(TRIM(email)))`.

### Начальная учётная запись администратора
В миграциях и коде **нет фиксированных зашитых паролей администратора**. Инициализация первого администратора выполняется компонентом `AdminBootstrapInitializer` при старте приложения (только если в БД ещё нет ни одного `ADMIN`):
- через переменные окружения `APP_ADMIN_EMAIL` (по умолчанию `admin@cloudgaming.local`), `APP_ADMIN_NAME` (`System Admin`) и `APP_ADMIN_PASSWORD`;
- если `APP_ADMIN_PASSWORD` не задан, при первом запуске генерируется криптостойкий случайный 16-символьный пароль (`SecureRandom`) и выводится один раз в лог запуска.

---

## 4. Многопоточность, транзакции и N+1

* **Конкурентная работа пользователей:**
  - `SecurityContext` полностью stateless, без разделяемого изменяемого состояния;
  - пессимистические блокировки `PESSIMISTIC_WRITE` на `User`, `Game`, `GamingSession` и на записях `ADMIN` (`ORDER BY u.id ASC` для исключения deadlock при защите последнего администратора);
  - уникальность `email` на уровне БД (`UNIQUE` + `chk_users_email_lowercase`) с обработкой `DataIntegrityViolationException → 409 Conflict`.
* **Атомарный откат (`scheduleMaintenance`):** обновление слотов игры и завершение всех активных/приостановленных сессий выполняются в единой транзакции с полным откатом при сбое.
* **Отсутствие N+1:** все списки сессий (`GET /sessions`, `GET /sessions/detailed` для `ADMIN` и `USER`) используют `JOIN FETCH`, а фильтрация `GET /games?hasSlots=...` выполняется за 1 SQL-запрос (подтверждено подсчётом `PrepareStatementCount == 1` через Hibernate Statistics).

---

## 5. Тестирование

В проекте **61 тест**, все проходят без доступа к основной PostgreSQL БД (тесты используют изолированную in-memory H2 в режиме `MODE=PostgreSQL`):
* **45 юнит-тестов без запуска Spring-контекста** (~0.2 с): `AuthServiceTest`, `AdminStatsServiceTest`, `UserServiceTest`, `GameServiceTest`, `GamingSessionServiceTest`.
* **16 интеграционных тестов (`@SpringBootTest`):**
  - `DatabaseIntegrationTest` (5 тестов): связи/FK, защита целостности при удалении, откат транзакции при сбое, N+1 (`PrepareStatementCount == 1`), миграция старых данных `V1/V2 → V3`.
  - `SecurityApiIntegrationTest` (7 тестов): реальные HTTP Basic запросы (`401`/`403` с проверкой неизменности БД, изоляция Alice/Bob, права `ADMIN`, защита последнего администратора, мигрированный пользователь, валидация длины полей и запрет `:`, `AdminBootstrapInitializer`).
  - `ConcurrencyIntegrationTest` (4 теста): конкурентная регистрация одного email, гонка 10 пользователей за 2 слота игры, параллельные запуски сессий одного пользователя сверх лимита, параллельные запросы 6 пользователей без утечек контекста.

---

## 6. Инструкция по запуску и проверке

### Шаг 1. Запуск PostgreSQL 18 в Docker
```bash
docker compose up -d
```
БД поднимается на порту `5433` (данные сохраняются в volume `/var/lib/postgresql`).

### Шаг 2. Запуск приложения
Укажите пароль для начального администратора (или опустите `APP_ADMIN_PASSWORD`, чтобы сгенерировать случайный пароль в логах):
```bash
APP_ADMIN_PASSWORD=AdminPass123! mvn spring-boot:run
```
Сервер доступен по адресу `http://localhost:8080`.

### Шаг 3. Запуск тестов
```bash
mvn test
```

### Шаг 4. Прогон API-сценариев через `curl`
```bash
ADMIN_PASSWORD=AdminPass123! bash requests.sh
```
Скрипт проверяет все положительные и ошибочные сценарии от лица анонимного клиента, двух обычных пользователей (`Alice`, `Bob`) и `ADMIN` (`401`, `403` с проверкой неизменности данных, `400`, `404`, `409`, откат техобслуживания и работу без N+1).
