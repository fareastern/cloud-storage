# Архитектура Cloud Storage

## Описание

`front/` - готовый клиент, а `back/` - Spring Boot приложение, предоставляющее REST API на корневых путях `/login`, `/logout`, `/file` и `/list`. PostgreSQL хранит пользователей, сессии и метаданные файлов, а локальная файловая система хранит бинарное содержимое.

Исходная спецификация yaml указывала server URL с `/cloud`. В текущей реализации был соблюден контракт с FRONT, который строит запросы от `VUE_APP_BASE_URL=http://localhost:8080` к корневым путям без `/cloud`. Другие расширения FRONT: Bearer-вариант `auth-token`, необработанные бинарные данные для скачивания, массив `/list` с `editedAt` и `filename` для переименования - перечислены в `README.md` в разделе "Отклонения от исходной спецификации yaml".

Направление вызовов и ответственность компонентов отображены на схеме ниже. FRONT обращается к security pipeline, в котором `AuthTokenFilter` проверяет сессию до передачи запроса контроллеру. Контроллер вызывает сервис бизнес-логики. `AuthService` использует репозитории для работы с пользователями и сессиями, а `FileService` координирует репозитории метаданных и `FileStorage`. PostgreSQL не хранит бинарные данные; `LocalFileStorage` не принимает решений об авторизации.
```mermaid
flowchart LR
    FRONT[Vue FRONT] -->|HTTP + auth-token| FILTER[Security pipeline, AuthTokenFilter]
    FILTER --> CONTROLLER[REST Controller]
    CONTROLLER --> AUTH[AuthService]
    CONTROLLER --> FILES[FileService]
    AUTH --> REPOSITORIES[Spring Data JPA repositories]
    FILES --> REPOSITORIES
    REPOSITORIES --> DB[(PostgreSQL)]
    FILES --> STORAGE[FileStorage<br/>LocalFileStorage]
    STORAGE --> FS[(Filesystem)]
```

## Слои BACK

- `controller` - HTTP-слой. `AuthController` реализует вход и выход, а `FileController` принимает параметры и multipart-данные, делегирует операции сервисам, преобразует доменные `StoredFile` в HTTP DTO `FileResponse` и формирует HTTP-ответ скачивания с `Content-Disposition`.
- `security` - `AuthTokenFilter` извлекает заголовок `auth-token`, принимает токен в исходной форме или с префиксом `Bearer `, проверяет сессию и помещает идентификатор пользователя в `SecurityContext`. `SecurityConfig` задаёт stateless security, отключает CSRF для token API и определяет CORS.
- `service` - бизнес логика приложения: `AuthService` реализует проверку пароля, создание и отзыв токена. `FileService` реализует правила владения файлами, уникальность имени пользователя, валидацию имени, ограничение `limit` и взаимодействие БД с файловым хранилищем.
- `repository` - `UserRepository`, `AuthTokenRepository` и `StoredFileRepository` - это Spring Data JPA-интерфейсы. Они содержат только операции persistence (работа с базой данных).
- `storage` - `FileStorage` - интерфейс хранения бинарных данных с операциями `store`, `resolve` и `delete`. `LocalFileStorage` - реализация на локальной файловой системе: создаёт каталоги пользователя, записывает поток, возвращает путь и удаляет файл.
- `dto` - `ApiDtos` содержит request/response-модели HTTP API: `LoginRequest`, `LoginResponse`, `RenameRequest`, `FileResponse`, `ErrorResponse` и `LoginErrorResponse`.
- `exception` - `ApiException` - HTTP-статус и сообщение. `InvalidCredentialsException` - ошибки учётных данных. `ApiExceptionHandler` - формирует JSON-ответы и записывает непредвиденные исключения со стеком вызовов в журнал, а `AuthTokenFilter` - формирует ответ `401`, поскольку ошибки аутентификации возникают до MVC-контроллеров.

## Аутентификация

Пароли сверяются `BCryptPasswordEncoder`. После успешного `POST /login` `AuthService` генерирует 32 случайных байта через `SecureRandom`, кодирует их Base64 URL-safe и сохраняет только SHA-256-хеш в `auth_tokens`. Срок сессии настраивается через `TOKEN_EXPIRATION`, по умолчанию `PT24H`.

`POST /logout` устанавливает `revoked_at`; повторное использование токена возвращает `401`. Защищённые запросы принимают `auth-token: <opaque-token>` и `auth-token: Bearer <opaque-token>`: первый формат описан исходным контрактом, второй использует подготовленный FRONT.

Неверный логин и неверный пароль сознательно дают одну и ту же ошибку «Неверный логин или пароль». Это не позволяет внешнему пользователю определить, существует ли конкретный логин. FRONT технически позволяет передать разные массивы `email` и `password`, но разделение этих ошибок раскрыло бы факт существования пользователя; поэтому BACK возвращает безопасный пустой массив `email` и общее сообщение в `password`.

## CORS

`SecurityConfig` включает CORS для всех путей через `CorsConfigurationSource`. Список разрешённых origins читается из `cloud.cors.allowed-origins`, который в `application.yml` по умолчанию содержит `http://localhost:8081` и `http://127.0.0.1:8081`. Разрешены методы `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS`, заголовки `Content-Type` и `auth-token`, а `Content-Disposition` и `Content-Type` доступны браузерному клиенту как exposed headers. `allowCredentials=true` соответствует настройке Axios `withCredentials=true` в FRONT.

## Файловое хранилище

Физический путь файла имеет вид `<STORAGE_ROOT>/<user-id>/<uuid>`. `UUID` не связан с пользовательским именем, поэтому имя файла не может изменить путь хранения. В БД хранится соответствие пользователя, логического `filename` и `storage_key`.

`storage_key` — это уникальный идентификатор физического объекта хранения, а не пользовательское имя и не самостоятельная «UUID-файл». `FileService` запрещает пустые имена, `.`/`..`, прямой и обратный слеш, управляющие символы и длину больше 255. `LocalFileStorage` принимает только UUID-ключи формата `[a-f0-9-]{36}`, нормализует путь и проверяет, что он остался внутри корня. Все операции поиска используют `userId`, поэтому пользователь не может получить метаданные другого пользователя.

Запись файловой системы и PostgreSQL не являются атомарной транзакцией. При немедленной ошибке сохранения метаданных после записи файла выполняется удаление физического файла. При ошибке удаления физического файла транзакция метаданных откатывается. Аварийная остановка процесса или поздняя ошибка БД всё ещё могут привести к несогласованности.

## База данных

Выбрана PostgreSQL, потому что проекту требуется реляционное хранение пользователей, сессий и файловых метаданных с внешними ключами, уникальными ограничениями, индексами и транзакциями. Бинарные данные вынесены в файловую систему, чтобы размер файлов не нагружал таблицы.

```mermaid
erDiagram
    USERS ||--o{ AUTH_TOKENS : owns
    USERS ||--o{ FILES : owns
    USERS {
      bigint id PK
      varchar login UK
      varchar password_hash
      timestamptz created_at
    }
    AUTH_TOKENS {
      bigint id PK
      varchar token_hash UK
      bigint user_id FK
      timestamptz created_at
      timestamptz expires_at
      timestamptz revoked_at
    }
    FILES {
      bigint id PK
      bigint user_id FK
      varchar filename
      varchar storage_key UK
      bigint size
      varchar content_type
      timestamptz created_at
      timestamptz updated_at
    }
```

В ER-диаграмме связи `USERS → AUTH_TOKENS` и `USERS → FILES` имеют тип «один ко многим»: у пользователя может быть несколько сессий и файлов, но каждая сессия и каждый файл принадлежат ровно одному пользователю.

Flyway `V1__initial_schema.sql` создаёт `users`, `auth_tokens` и `files`. `users.id` — стабильный внутренний первичный ключ; `login` уникален, чтобы один логин соответствовал одному пользователю; `password_hash` хранит BCrypt-результат вместо исходного пароля; `created_at` фиксирует момент создания. `auth_tokens.token_hash` уникален, чтобы один токен соответствовал одной сессии, а исходный токен не попадал в БД; `user_id` — внешний ключ с каскадным удалением; `expires_at` и `revoked_at` позволяют определить активность сессии; фактический частичный индекс `idx_auth_tokens_active` имеет ключи `(token_hash, expires_at)` и условие `revoked_at IS NULL`. `files.user_id` обеспечивает владение файлами; пара `(user_id, filename)` уникальна, чтобы в одном пользовательском каталоге не было неоднозначных имён; `storage_key` уникален и связывает метаданные с идентификатором физического объекта; `size` нужен списку файлов; `content_type` используется при скачивании; `updated_at` является persistence-полем, из которого `FileService` формирует API/DTO-поле `editedAt` в миллисекундах Unix epoch; индекс `idx_files_user_created_at` имеет ключи `(user_id, created_at DESC)` и используется запросом ограниченного списка пользователя.

## Конфигурация и запуск

Основная конфигурация находится в `back/src/main/resources/application.yml`. Профиль `docker` меняет хост PostgreSQL и путь хранилища. Профиль `dev` читает `DEMO_USER_LOGIN` и `DEMO_USER_PASSWORD` и создаёт локального пользователя после миграций; Flyway не создаёт пользователей.

Docker Compose запускает `postgres` и `backend`. Volumes `postgres_data` и `file_storage` сохраняют данные. BACK слушает `8080`.
