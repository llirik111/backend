# Gym Management Service

[![CI](https://github.com/llirik111/backend/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/llirik111/backend/actions/workflows/ci.yml)

REST-сервис управления фитнес-клубом (клиенты, абонементы, посещения зала, распределение шкафчиков и ролевая модель доступа `USER` / `ADMIN`).

## Требования к окружению

Для запуска приложения необходимы:

- **Java 21** (JRE или JDK 21+)
- **PostgreSQL 18** (установленный локально либо запущенный в контейнере **Docker** / **Docker Compose v2+**)
- Свободный сетевой порт приложения (по умолчанию `8080`) и доступ к порту PostgreSQL (по умолчанию `5432`)

Для сборки проекта и запуска интеграционных тестов с Testcontainers дополнительно требуются **Apache Maven 3.9+** и запущенный **Docker Engine**.

## Порядок запуска приложения из собранного JAR-файла

### 1. Подготовка базы данных PostgreSQL 18

Если используется Docker Compose из репозитория, запустите контейнер с PostgreSQL 18:

```bash
docker compose up -d
```

Либо подготовьте пустую базу данных в существующем экземпляре PostgreSQL 18 (схема таблиц создаётся и обновляется автоматически при старте приложения через миграции **Flyway** `V1`–`V4`).

### 2. Получение исполняемого JAR-файла

- **Из артефактов CI:** откройте успешный запуск workflow **CI** во вкладке **Actions** на GitHub, скачайте артефакт `gym-management-jar` и распакуйте из ZIP-архива файл `http-starter-1.0-SNAPSHOT.jar`.
- **Локальная сборка (альтернативно):**
  ```bash
  mvn clean package -DskipTests
  ```
  Собранный исполняемый файл появится по пути `target/http-starter-1.0-SNAPSHOT.jar`.

### 3. Запуск JAR-файла

При стандартных параметрах подключения к БД (`jdbc:postgresql://localhost:5432/postgres`, пользователь `postgres`, пароль `postgres`):

```bash
java -jar http-starter-1.0-SNAPSHOT.jar
```

При необходимости переопределите параметры окружения через переменные среды (или аргументы командной строки `--spring.datasource.url=...`):

| Переменная окружения | Значение по умолчанию | Описание |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP-порт приложения |
| `DB_URL` | `jdbc:postgresql://localhost:5432/postgres` | JDBC URL базы данных PostgreSQL 18 |
| `DB_USER` | `postgres` | Пользователь базы данных |
| `DB_PASSWORD` | `postgres` | Пароль базы данных |
| `ADMIN_BOOTSTRAP_ENABLED` | `true` | Автосоздание учётной записи администратора при старте |
| `ADMIN_USERNAME` | `admin` | Логин администратора по умолчанию |
| `ADMIN_PASSWORD` | `admin123` | Пароль администратора по умолчанию |

Пример запуска с пользовательскими параметрами подключения (Linux / macOS):

```bash
DB_URL="jdbc:postgresql://localhost:5432/postgres" \
DB_USER="postgres" \
DB_PASSWORD="postgres" \
SERVER_PORT=8080 \
java -jar http-starter-1.0-SNAPSHOT.jar
```

Пример запуска в Windows PowerShell:

```powershell
$env:DB_URL="jdbc:postgresql://localhost:5432/postgres"
$env:DB_USER="postgres"
$env:DB_PASSWORD="postgres"
$env:SERVER_PORT="8080"
java -jar http-starter-1.0-SNAPSHOT.jar
```

### 4. Проверка работоспособности

После старта проверьте доступность сервиса:

```bash
curl http://localhost:8080/ping
```

Ожидаемый ответ:

```json
{"message":"pong"}
```

## Запуск тестов

- Только модульные (юнит) тесты без запуска Spring-контекста:
  ```bash
  mvn test
  ```
- Полная проверка проекта (модульные тесты + интеграционные тесты с автоматическим поднятием PostgreSQL 18 через Testcontainers):
  ```bash
  mvn verify
  ```
