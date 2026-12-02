# ИИ-тренажёр собеседований

Курсовой проект на Java 21, Spring Boot и PostgreSQL. Порядок реализации описан в [ROADMAP.md](docs/ROADMAP.md), модель данных открывается в diagrams.net из [database.drawio](database.drawio). Корень Maven-проекта находится в папке `requirements`.

## Запуск первого этапа

Нужны JDK 21, Maven 3.6.3+ и Docker с Compose. Выполняйте команды из этой папки в PowerShell.

```powershell
$env:POSTGRES_PASSWORD = Read-Host "Пароль локальной PostgreSQL" -MaskInput
docker compose up -d --wait
mvn spring-boot:run
```

PostgreSQL по умолчанию слушает `127.0.0.1:5432`, база и пользователь называются `interview`. При занятом порте задайте `POSTGRES_PORT` до запуска обеих команд. Для существующей базы можно задать `JDBC_DATABASE_URL`, `POSTGRES_USER` и `POSTGRES_PASSWORD`. Flyway применяет миграции при старте. Spring Security использует стандартную конфигурацию Spring Boot до реализации авторизации на втором этапе. Веб-интерфейс появится на следующих этапах.

`docker compose down` останавливает базу и сохраняет данные в именованном томе.

## Интеграционные тесты

`mvn verify` запускает тесты на отдельном PostgreSQL 17 через Testcontainers. Запуск Compose для этого не требуется. Для прогона без Docker задайте `TEST_JDBC_URL`, `TEST_DB_USER` и `TEST_DB_PASSWORD` для отдельной пустой тестовой базы PostgreSQL 17. Пользователь базы должен иметь право создавать таблицы. Тесты применяют миграции и выполняют SQL-операции с тестовыми данными.

Результаты первого этапа записаны в [DEFENSE.md](docs/DEFENSE.md).
