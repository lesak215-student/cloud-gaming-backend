# Cloud Gaming Platform — Backend (Лабораторные работы 1–5)

[![CI](https://github.com/lesak215-student/cloud-gaming-backend/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/lesak215-student/cloud-gaming-backend/actions/workflows/ci.yml)

**ФИО:** Коробов Алексей Андреевич  
**Группа:** Б9124-02.03.01мо  
**Предметная область:** Платформа облачного гейминга (Cloud Gaming Platform)

### Выполненные задания
1. **Задание 1:** Базовый HTTP-сервис облачного гейминга на чистом Java HTTP Server.
2. **Задание 2:** Миграция на Spring Boot, REST API, валидация и юнит-тесты без Spring-контекста.
3. **Задание 3:** Персистентность в PostgreSQL 18, Spring Data JPA, Flyway-миграции, транзакции и устранение N+1.
4. **Задание 4:** Аутентификация, регистрация, роли (`USER`, `ADMIN`), изоляция ресурсов и конкурентный доступ.
5. **Задание 5:** Непрерывная интеграция (CI/CD) в GitHub Actions: компиляция, юнит- и интеграционные тесты на PostgreSQL 18 (Testcontainers), публикация отчётов и сборка исполняемого JAR-артефакта.

---

## 1. Стек технологий

* **Язык:** Java 21
* **Фреймворк:** Spring Boot 3.3.5 (Spring Web, Spring Security 6.3, Spring Data JPA, Bean Validation)
* **СУБД:** PostgreSQL 18 (`postgres:18-alpine` в Docker Compose и Testcontainers)
* **Миграции БД:** Flyway (`flyway-core`, `flyway-database-postgresql`)
* **Хеширование паролей:** BCrypt (`BCryptPasswordEncoder`)
* **Тестирование:** JUnit 5, Spring Boot Test (`@SpringBootTest`, `MockMvc`), Spring Security Test, Testcontainers (`postgres:18-alpine`), In-Memory Proxy Repositories
* **CI/CD:** GitHub Actions (`.github/workflows/ci.yml`), кеширование зависимостей Maven
* **Сборщик:** Maven 3.9+

---

## 2. Требования к окружению для запуска приложения

Для запуска собранного приложения (JAR) необходимы:
* **Java Runtime / JDK:** версия **21** или выше (`java -version`).
* **PostgreSQL 18** (локально либо в контейнере через **Docker** + **Docker Compose** из [docker-compose.yml](docker-compose.yml)).
* **Свободные порты:**
  - `8080` — HTTP-порт приложения (переопределяется через `--server.port=<port>` или `SERVER_PORT`);
  - `5433` — порт PostgreSQL 18 из `docker-compose.yml` (переопределяется через `SPRING_DATASOURCE_URL`).
* **Переменные окружения:**
  - `APP_ADMIN_PASSWORD` — **обязательна при первом запуске** на базе без администраторов (6–72 символа, задаёт пароль начального `ADMIN`; при повторных запусках, когда администратор уже создан в БД, не требуется);
  - `APP_ADMIN_EMAIL` — email начального администратора (по умолчанию `admin@cloudgaming.local`);
  - `APP_ADMIN_NAME` — имя начального администратора (по умолчанию `System Admin`);
  - `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` — опционально, если используется внешняя БД вместо `docker-compose.yml` (по умолчанию `jdbc:postgresql://localhost:5433/cloud_gaming`, `cloud_gaming` / `cloud_gaming`).

Для сборки из исходников и прогона интеграционных тестов дополнительно требуются **Maven 3.9+** и запущенный **Docker** (для Testcontainers `postgres:18-alpine`).

---

## 3. Порядок запуска приложения из собранного JAR-файла

### Шаг 1. Получите исполняемый JAR-файл
* **Из артефакта GitHub Actions (CI):** откройте последний успешный запуск workflow **CI** на вкладке **Actions** для ветки `main`, скачайте артефакт `cloud-gaming-platform-jar` и распакуйте `cloud-gaming-platform-1.0-SNAPSHOT.jar`.
* **Либо соберите локально:**
  ```bash
  mvn clean package -DskipTests
  ```
  Исполняемый JAR-файл появится по пути `target/cloud-gaming-platform-1.0-SNAPSHOT.jar`.

### Шаг 2. Запустите PostgreSQL 18
```bash
docker compose up -d
```
СУБД поднимется на порту `5433` (база `cloud_gaming`, пользователь и пароль `cloud_gaming`, данные сохраняются в volume `/var/lib/postgresql`).

### Шаг 3. Запустите приложение из JAR-файла
При первом запуске укажите пароль первого администратора через переменную окружения `APP_ADMIN_PASSWORD`:
```bash
APP_ADMIN_PASSWORD=AdminPass123! java -jar cloud-gaming-platform-1.0-SNAPSHOT.jar
```
(Если собирали локально, укажите путь `target/cloud-gaming-platform-1.0-SNAPSHOT.jar`.)

При подключении к другой БД PostgreSQL 18 параметры можно переопределить через переменные окружения или аргументы командной строки:
```bash
APP_ADMIN_PASSWORD=AdminPass123! \
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/cloud_gaming \
SPRING_DATASOURCE_USERNAME=cloud_gaming \
SPRING_DATASOURCE_PASSWORD=cloud_gaming \
java -jar cloud-gaming-platform-1.0-SNAPSHOT.jar --server.port=8080
```
При старте Flyway автоматически применит миграции `V1`, `V2`, `V3`, Hibernate проверит схему (`ddl-auto=validate`), а `AdminBootstrapInitializer` создаст начального администратора.

### Шаг 4. Проверьте работу сервиса
```bash
curl http://localhost:8080/ping
ADMIN_PASSWORD=AdminPass123! bash requests.sh
```
Для запуска напрямую из исходников через Maven также доступен вариант:
```bash
APP_ADMIN_PASSWORD=AdminPass123! mvn spring-boot:run
```

---

## 4. CI/CD (GitHub Actions)

Конфигурация пайплайна хранится в [`.github/workflows/ci.yml`](.github/workflows/ci.yml) и запускается автоматически:
* при создании и обновлении любого **Pull Request** в ветку `main`;
* при каждом **push** в ветку `main`.

### Этапы пайплайна
1. **Среда и кеширование:** чистый раннер `ubuntu-latest`, JDK 21 (`temurin`), автоматическое кеширование зависимостей Maven (`~/.m2/repository`).
2. **Компиляция:** `mvn -B clean test-compile`.
3. **Юнит-тесты (46 тестов без Spring-контекста):** `mvn -B test -Dtest='app.service.*Test'`.
4. **Интеграционные тесты (16 тестов на PostgreSQL 18 через Testcontainers):** `mvn -B test -Dtest='app.integration.*Test'`. При каждом запуске поднимается чистый контейнер `postgres:18-alpine`, автоматически применяются Flyway-миграции; тесты очищают состояние перед каждым кейсом и не зависят от порядка выполнения.
5. **Публикация и сохранение результатов тестов (`if: always()`):** сводка по всем тест-сьютам и упавшим тестам публикуется в **GitHub Actions Job Summary**, а полные Surefire-отчёты (`target/surefire-reports/**`) загружаются как артефакт `test-results` — в том числе при падении проверок.
6. **Сборка и публикация исполняемого JAR (`if: success()`):** только после успешного прохождения компиляции и всех тестов выполняется `mvn -B package -DskipTests`, и собранный fat JAR загружается как артефакт `cloud-gaming-platform-jar`. При падении любой проверки CI завершается с ошибкой, и JAR-артефакт не публикуется.

---

## 5. Архитектура безопасности и матрица доступа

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

При отказе (`401 Unauthorized` / `403 Forbidden`) возвращается единый JSON `ErrorResponse`, а состояние базы данных остаётся полностью неизменным.

---

## 6. Миграции БД, многопоточность и тестирование

* **Миграции Flyway (`V1`, `V2`, `V3`):**
  - `V1__create_tables.sql` — таблицы `users`, `games`, `gaming_sessions`.
  - `V2__add_notes_to_gaming_sessions.sql` — колонка `notes` в `gaming_sessions`.
  - `V3__add_auth_and_roles_to_users.sql` — добавление `password_hash` (nullable, без единого общего пароля для старых пользователей) и `role` (`NOT NULL DEFAULT 'USER'`), разрешение возможных коллизий регистра (`Alice@example.com` vs `alice@example.com`) с защитой от длины `VARCHAR(255)`, нормализация email и уникальный индекс `uq_users_email_lower`. Мигрированный пользователь активируется администратором через `PUT /users/{id}/password`.
* **Начальный администратор:** создаётся компонентом `AdminBootstrapInitializer` при старте (только если в БД нет ни одного `ADMIN`). Пароли не хранятся в коде/миграциях и никогда не пишутся в логи.
* **Конкурентность, транзакции и N+1:** пессимистические блокировки `PESSIMISTIC_WRITE`, атомарный rollback в `scheduleMaintenance`, `JOIN FETCH` и проверка `PrepareStatementCount == 1` через Hibernate Statistics.
* **Тесты (62 теста):**
  - `mvn test` — запускает все 46 юнит-тестов без Spring-контекста и 16 интеграционных тестов на PostgreSQL 18 (Testcontainers).
