# Граф проекта CossakText

Этот документ описывает архитектуру, связи между компонентами, основные потоки данных и карту поиска багов в проекте **CossakText** (Spring Boot 3.5.5, Java 21, PostgreSQL, Flyway).

---

## 1. Общая схема зависимостей

```mermaid
flowchart LR
    Client["Клиент / Frontend (localhost:8081)"] --> Security["SecurityConfig + JwtFilter"]
    Security --> UserCtrl["UserController"]
    Security --> AdminCtrl["AdminController (/admin/**)"]
    Security --> ImgCtrl["CossakImageController"]
    UserCtrl -.-> ExHandler["GlobalExceptionHandler"]
    AdminCtrl -.-> ExHandler
    ImgCtrl -.-> ExHandler

    UserCtrl --> UserSvc["UserService"]
    UserCtrl --> JwtSvc["JwtService"]
    AdminCtrl --> AdminSvc["AdminService"]
    AdminSvc --> UserSvc
    AdminSvc --> UserRepo
    AdminSvc --> ImgRepo
    Security --> JwtSvc
    Security --> UDS["MyUserDetailsService"]
    UserSvc --> UserRepo["UserRepository"]
    UserSvc --> InstRepo["InstitutionRepository"]
    UDS --> UserRepo

    ImgCtrl --> ImgSvc["CossakImageService"]
    ImgSvc --> ImgRepo["CossakImageRepository"]
    ImgSvc --> UserRepo
    ImgSvc --> Storage["ImageStorageService"]

    App["CossakTextApplication (@EnableScheduling)"] --> Worker["RecognitionWorker"]
    Worker --> ImgRepo
    Worker --> Storage
    Worker --> Translator["CertificateTranslatorService"]
    Translator --> ExtAPI["Внешний сервис распознавания (:8000/api/transcript)"]

    UserRepo --> DB[("PostgreSQL (users)")]
    ImgRepo --> DB2[("PostgreSQL (cossak_images)")]
    Storage --> Disk["Локальный диск (uploads/cossak-images)"]
```

---

## 2. Карта модулей и файлов

### Точка входа и конфигурация
- `src/main/java/ru/Lyalin/CossakText/CossakTextApplication.java` — запуск Spring Boot и `@EnableScheduling` для фонового воркера.
- `src/main/resources/application.properties` — настройки БД, Flyway, JWT (обязательный `JWT_SECRET` в Base64, `jwt.expiration`), лимиты multipart (`20MB`), путь хранения файлов (`app.lyalin.image-storage-dir`), URL внешнего сервиса (`app.lyalin.cossak-api-url`).
- `compose.yaml` — контейнер PostgreSQL (`cossak_images`, порт `5432`).
- `src/main/java/ru/Lyalin/CossakText/config/SecurityConfig.java` — stateless-безопасность, BCrypt (strength 12), CORS (`http://localhost:8081`), открытые маршруты (`/register`, `/login`, `OPTIONS /**`).
- `src/main/java/ru/Lyalin/CossakText/config/JwtFilter.java` — извлечение `Bearer`-токена, проверка через `JwtService`, загрузка пользователя через `MyUserDetailsService`.

### Контроллеры и обработка ошибок
- `src/main/java/ru/Lyalin/CossakText/controllers/UserController.java` — `/register`, `/login`, `/username`, `/me`.
- `src/main/java/ru/Lyalin/CossakText/controllers/AdminController.java` — управление заведением и связанными пользователями под `/admin` (требует роль `ADMIN`):
  - `GET /admin/users` — список пользователей заведения текущего админа
  - `POST /admin/users` — создание пользователя, привязанного к заведению админа
  - `PATCH /admin/users/{id}/role` — смена роли (`USER`/`ADMIN`) пользователя своего заведения
  - `DELETE /admin/users/{id}/institution` — отвязка пользователя от заведения
  - `GET /admin/images` — история распознавания изображений по всем пользователям заведения (`page`, `size`, `q`)
- `src/main/java/ru/Lyalin/CossakText/controllers/CossakImageController.java` — CRUD и операции с изображениями под `/cossak`:
  - `GET /cossak/all` — страница изображений пользователя с байтами (`page` от 0, `size` от 1 до 5, до 40 МиБ бинарных данных). Для каталога без байтов используется `/cossak/history`
  - `GET /cossak/history` — пагинированная история (`page`, `size`, `q`)
  - `GET /cossak/{id}` — детали изображения
  - `GET /cossak/{id}/original` — бинарная отдача оригинального изображения с `Cache-Control`
  - `GET /cossak/{id}/translated` — бинарная отдача распознанного изображения с `Cache-Control`
  - `POST /cossak/add` — загрузка изображения (возвращает `202 Accepted` и `Location: /cossak/{id}/status`)
  - `GET /cossak/{id}/status` — статус распознавания (включая `errorMessage` при `FAILED`)
  - `POST /cossak/{id}/retry` — повторный запуск при статусе `FAILED`
  - `POST /cossak/retry-failed` — массовый повторный запуск всех `FAILED`-задач пользователя
  - `GET /cossak/service-status` — проверка готовности по `OCR_HEALTH_URL` (требуется 2xx). Без настройки проверяется наличие маршрута OCR (2xx или 405)
  - `PUT /cossak/{id}/transcript` — сохранение исправленного текста (`correctedText`)
  - `GET /cossak/{id}/transcript` — скачивание `.txt` файла
  - `DELETE /cossak/{id}` — удаление записи и файлов
- `src/main/java/ru/Lyalin/CossakText/controllers/GlobalExceptionHandler.java` — централизованный маппинг исключений из `exceptions/*` и Spring/JWT в `ErrorResponseDto`.

### Сервисы
- `UserService` — регистрация пользователя с проверкой пароля (до 72 байт UTF-8). Публичная регистрация администратора создаёт новое учреждение. Роли сотрудников меняет администратор учреждения. Если администратора у существующего учреждения нет, назначение выполняет оператор с доступом к БД.
- `MyUserDetailsService` — загрузка `User` для Spring Security.
- `JwtService` — генерация и валидация HS256 JWT.
- `CossakImageService` (реализует `ICossakImageService`) — бизнес-логика загрузки, проверки прав владельца (`findOwnedImage`, `lockOwnedImage`), истории, редактирования транскрипта и удаления.
- `ImageStorageService` — сохранение/чтение/удаление файлов в `uploads/cossak-images`, проверка содержимого через `ImageIO` с ограничением на 25 млн пикселей до декодирования, откат файла при rollback транзакции (`saveUntilCommit`), защита от path traversal (`resolveImagePath`).
- `RecognitionWorker` — `@Scheduled`-воркер (по умолчанию каждые `2000 мс`), забирает задачу из БД, отправляет во внешний сервис, сохраняет результат.
- `CertificateTranslatorService` — HTTP-клиент (`RestClient`, connect timeout 5s, read timeout 60s) к `app.lyalin.cossak-api-url`.

### Сущности, Enum и Репозитории
- `entities/User.java` — таблица `users`, реализует `UserDetails`.
- `entities/CossakImage.java` — таблица `cossak_images`, хранит имена файлов, `text`, `correctedText`, `recognitionStatus`, `recognitionClaim` (`UUID`), `recognitionStartedAt`.
- `enums/RecognitionStatus.java` — `PENDING`, `PROCESSING`, `DONE`, `FAILED`.
- `enums/Role.java` — роли пользователя.
- `repositories/UserRepository.java` — поиск пользователя по `username`.
- `repositories/CossakImageRepository.java` — выборки по владельцу, поиск по транскрипту (`searchTranscripts`), пессимистичные блокировки (`lockById`, `lockOwnedById`) и нативный запрос очереди `lockNextRecognition` (`FOR UPDATE SKIP LOCKED`).

### База данных (Flyway)
- `src/main/resources/db/migration/V1_1__Create_Cossak_image_table.sql` … `V1_11__Widen_recognition_transcript.sql` — эволюция схемы БД (`users` включая `email` и `institution_id`, `institutions`, `cossak_images`, хранение файлов на диске, уникальность `username`, `corrected_text`, поля очереди, ошибки распознавания и транскрипт OCR типа `text`).

### Тесты
- `src/test/java/ru/Lyalin/CossakText/CossakTextApplicationTests.java`
- `src/test/java/ru/Lyalin/CossakText/CossakImageServiceTests.java`
- `src/test/java/ru/Lyalin/CossakText/CossakUploadValidationTests.java`
- `src/test/java/ru/Lyalin/CossakText/RecognitionWorkerTests.java`

---

## 3. Основные потоки выполнения

1. **Аутентификация:**
   `POST /register` -> `UserController` -> `UserService` -> `UserRepository` (`users`).
   `POST /login` -> `UserController` -> `AuthenticationManager` (`MyUserDetailsService`) -> `JwtService` -> `JwtDto`.
   Защищённые запросы -> `JwtFilter` -> `JwtService` + `MyUserDetailsService` -> `SecurityContextHolder`.

2. **Загрузка изображения:**
   `POST /cossak/add` -> `CossakImageController` -> `CossakImageService.saveCossakImage`:
   проверка расширения и `Content-Type` (`jpg/jpeg/png`) -> декодирование через `ImageStorageService.validateImage` -> запись файла через `saveUntilCommit` -> сохранение `CossakImage` со статусом `PENDING`.

3. **Фоновое распознавание:**
   `RecognitionWorker.processNext()` -> `CossakImageRepository.lockNextRecognition` (берёт `PENDING` или зависшие `PROCESSING` старше 5 минут) -> `startRecognition` (ставит `PROCESSING` + `UUID claim`) -> `CertificateTranslatorService.getTranscript` -> `ImageStorageService.validateImage` -> `saveUntilCommit` -> `finishRecognition(DONE)` (или `FAILED` при исключении).

4. **Удаление:**
   `DELETE /cossak/{id}` -> `CossakImageService.deleteCossakImageById` -> `lockOwnedImage` -> удаление записи в БД -> в `afterCommit()` удаление оригинального и переведённого файлов через `ImageStorageService.deleteQuietly`.

---

## 4. Куда смотреть при багах (Bug Triage)

| Симптом | Куда смотреть в первую очередь |
|---|---|
| **401 / не пускает с токеном / ошибки CORS** | `SecurityConfig.java`, `JwtFilter.java`, `JwtService.java`, `MyUserDetailsService.java` |
| **Ошибка при регистрации или входе** | `UserController.java`, `UserService.java`, `UserRepository.java`, миграция `V1_5` |
| **Файл не загружается / 400 / 413** | `CossakImageService.validateUploadedImage`, `ImageStorageService.validateImage`, `application.properties` (`max-file-size`), `GlobalExceptionHandler.java` |
| **Завис статус `PENDING` или `PROCESSING`** | `CossakTextApplication.java` (`@EnableScheduling`), `RecognitionWorker.java` (`CLAIM_TIMEOUT = 5 мин`), `CossakImageRepository.lockNextRecognition` |
| **Статус сразу переходит в `FAILED`** | Логи `RecognitionWorker`, `CertificateTranslatorService.java` (доступность `:8000/api/transcript`, таймаут 60с), `ImageStorageService.validateImage` |
| **Ошибка `409 Conflict` при скачивании/правке/retry** | `CossakImageService.requireRecognitionDone`, `CossakImageService.retryRecognition` |
| **Файл не найден на диске или ошибка пути** | `ImageStorageService.java` (`storageDirectory`, `resolveImagePath`), `application.properties` (`app.lyalin.image-storage-dir`) |
| **Неправильный статус HTTP или тело ошибки** | `GlobalExceptionHandler.java`, классы в `exceptions/*` |
| **Ошибки запуска БД / Flyway** | `compose.yaml`, `application.properties`, `src/main/resources/db/migration/*` |
