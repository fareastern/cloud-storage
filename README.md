# Cloud Storage

REST-сервис облачного хранения файлов. BACK реализован на Spring Boot исовместим с подготовленным FRONT из каталога `front/`: авторизация, выход, загрузка, скачивание, переименование, удаление и список файлов. FRONT оставлен в исходном виде без изменений.

## Состав проекта

```
back/                           Spring Boot, Flyway-миграции, тесты, Dockerfile
front/                          готовый клиент
docs/architecture.md            архитектура и ER-диаграмма
CloudServiceSpecification.yaml  исходный контракт
docker-compose.yml              PostgreSQL и BACK
```

## Стек

- Java 21, Spring Boot 3, Gradle;
- Spring Web, Security, Data JPA, Bean Validation;
- PostgreSQL и Flyway;
- файловая система для бинарных данных;
- JUnit 5, Mockito, Testcontainers;
- Docker и Docker Compose.

## Архитектура

PostgreSQL содержит пользователей, хеши сессий и метаданные файлов. Бинарные данные не хранятся в БД: `LocalFileStorage` записывает их в настроенный каталог по пути `<storage-root>/<user-id>/<uuid>`. Схема компонентов и ER-диаграмма в [docs/architecture.md](docs/architecture.md).

Пароль хранится только как BCrypt-хеш. Сервер создаёт токен из 32 случайных байт, возвращает его один раз и сохраняет только SHA-256-хеш токена. Сессия действует `TOKEN_EXPIRATION` (по умолчанию `PT24H`) либо до `POST /logout`.

## Запуск BACK через Docker Compose

1. Создайте локальный файл конфигурации из шаблона:

```bash
cp .env.example .env
```

2. В `.env` задайте локальные `DEMO_USER_LOGIN` и `DEMO_USER_PASSWORD`.

3. Запустите БД и BACK:

```bash
docker compose up --build
```

BACK доступен на `http://localhost:8080`, PostgreSQL — на
`localhost:5432`. Данные БД и файлов хранятся в Docker volumes
`postgres_data` и `file_storage`.

Compose включает профиль `dev`. После Flyway-миграций
`DevelopmentUserProvisioner` создаёт демо-пользователя из
`DEMO_USER_LOGIN` и `DEMO_USER_PASSWORD`.

## Запуск FRONT

После запуска BACK в другом терминале:

```bash
cd front
npm install
npm run serve
```

## Отклонения от исходной спецификации yaml

`CloudServiceSpecification.yaml` сохранен как исходный контракт. Однако есть ряд несостыковок между спецификацией и реальной реализацией FRONT, которые необходимо было учесть в BACK для совместимости, чтобы FRONT оставался в нетронутом виде.

| Область | Исходный YAML | FRONT | BACK | Объяснение |
|---|---|---|---|---|
| Адрес API | Префикс `/cloud` в `servers.url` | Формирует `/login`, `/logout`, `/file` и `/list` непосредственно от `VUE_APP_BASE_URL` | Обрабатывает корневые пути без `/cloud` | При `VUE_APP_BASE_URL=http://localhost:8080` добавление `/cloud` на BACK привело бы к несовпадению URL. BACK не использует `/cloud` |
| Заголовок `auth-token` | Токен без указанного префикса | Передаёт `Bearer <token>` из cookie | Принимает оба заголовка как с префиксом `Bearer`, так и без него | Bearer-форма фактически нужна для FRONT. Реализована поддержка обоих вариантов: `auth-token: <opaque-token>` и `auth-token: Bearer <opaque-token>`  Префикс снимается только при его наличии, затем проверяется тот же токен. |
| Ошибка `POST /login` со статусом 400 | `Error {message,id}` | В обработчике ошибки обращается к `res.data.email.length` и `res.data.password.length` | Возвращает `message`, `id`, а также безопасные массивы `email` и `password` | Использование только `message` и `id` привели бы к обращению к отсутствующим полям в форме входа. Поля не содержат и не отражают введённый пароль; `password` содержит только общее сообщение об ошибке. Исходный контракт `Error` сохранен в YAML. |
| Загрузка файла | Поля `hash` и `file` | Отправляет только `file`; `hash` не создаёт и не отправляет | Требует `file`; поле `hash` не использует | FRONT не передает поле, поэтому BACK его игнорирует, - в YAML `hash` сохранён. |
| Скачивание файла | Multipart-ответ по схеме `File` | Запрашивает `responseType: 'blob'`, создаёт браузерный `Blob` и ссылку для скачивания | Возвращает необработанные бинарные данные с `Content-Disposition` | FRONT не разбирает multipart-объект и ожидает именно бинарное тело. BACK реализован в соответствии с FRONT контрактом. |
| Переименование | Тело `{"name":"..."}` | Отправляет `{"filename":"..."}` | Принимает оба варианта; при наличии `name` использует его | Поддержка `filename` необходима фактическому FRONT. Поддержка `name` сохраняет совместимость с исходным YAML. |
| Список файлов | Один объект с `filename` и `size` | Обходит `res.data` как массив, отображает и сортирует `editedAt` | Возвращает массив объектов `filename`, `size`, `editedAt` | Без массива цикл обработки списка FRONT не соответствует ответу, а без `editedAt` теряются дата изменения и корректная сортировка. Ни массив, ни `editedAt` не были требованием исходного YAML. |


## Реализованные методы

| Метод | Путь | Запрос | Ответ |
|---|---|---|---|
| POST | `/login` | JSON `{"login":"...","password":"..."}` | `200 {"auth-token":"..."}` |
| POST | `/logout` | `auth-token` | `200` без тела, токен отозван |
| POST | `/file?filename=...` | `multipart/form-data`, часть `file` | `200` без тела |
| GET | `/file?filename=...` | `auth-token` | необработанное бинарное содержимое, `Content-Disposition` |
| PUT | `/file?filename=...` | JSON `{"filename":"..."}`; также поддерживается `{"name":"..."}` | `200` без тела |
| DELETE | `/file?filename=...` | `auth-token` | `200` без тела |
| GET | `/list?limit=...` | `auth-token`, `limit` от 1 до 1000 | массив `[{filename,size,editedAt}]` |

## Тесты

`AuthServiceTest` и `FileServiceTest` используют Mockito. Интеграционные `CloudStorageIntegrationTest` и `PersistenceRestartIntegrationTest` запускают реальный PostgreSQL через Testcontainers, выполняют Flyway-миграции при старте контекста и проверяют HTTP-жизненный цикл, изоляцию пользователей, истечение токена, ошибки файловой системы и сохранение данных после перезапуска контекста..

## ВАЖНО! Ограничение файловой системы и БД

PostgreSQL-транзакция и запись в локальную файловую систему не образуют одну атомарную транзакцию. При загрузке файл записывается до сохранения метаданных, а при немедленной ошибке БД код пытается удалить новый файл. При удалении сначала планируется удаление метаданных, затем удаляется физический файл; ошибка файловой системы откатывает транзакцию БД. Аварийное завершение процесса или поздняя ошибка БД всё равно могут оставить файл либо метаданные без физического файла.