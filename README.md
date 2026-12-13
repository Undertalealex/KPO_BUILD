# Build: приём домашних работ и проверка готовности к сборке

Микросервисный backend для приёма домашних работ. Студент отправляет ZIP с Gradle-проектом, система сохраняет его, синхронно проверяет готовность проекта к сборке и формирует **build report**. Преподаватель запрашивает аналитику по заданию: статусы проверок и итоговый вердикт «принято / отклонено».

Проект состоит из двух микросервисов. Единая точка входа - Kong API Gateway, развёртывание выполняется через Docker Compose. Сервисы общаются только синхронными REST/JSON-запросами.

- Kotlin 2.4, Ktor 3 (сервер и клиент), kotlinx.serialization;
- встроенная H2 и JDBC, у каждого сервиса своя база данных;
- два Gradle-подмодуля, Kong и Docker Compose.



## 1. Инструкция по запуску
Запуск всех компонентов:
```bash
docker compose up -d --build
```

| Что | URL |
|---|---|
| API Gateway, единая точка входа | http://localhost:8000 |
| Swagger UI | http://localhost:8090 |
| Список заданий в HTML | http://localhost:8000/api/assignments/view |
| Kong Admin API, только для чтения | http://localhost:8001/routes |

Демонстрационный сценарий:

```bash
# студент отправляет работу
curl -F student=Иванов -F assignment=hw-1 -F file=@examples/hw-good.zip http://localhost:8000/api/submissions
curl -F student=Петров -F assignment=hw-1 -F file=@examples/hw-bad.zip http://localhost:8000/api/submissions

# преподаватель запрашивает аналитику
curl http://localhost:8000/api/assignments/hw-1/report

# или открывает её в браузере
open http://localhost:8000/api/assignments/hw-1/report/view
```
API описан в [`docs/openapi.yaml`](docs/openapi.yaml), это же описание доступно через Swagger UI. Для ручных запросов есть Postman-коллекция [`docs/Build.postman_collection.json`](docs/Build.postman_collection.json).
В [`examples/`](examples) лежат готовые примеры:
- `hw-good.zip` - проходит все проверки;
- `hw-bad.zip` - отклоняется;
- `not-a-zip.txt` - пример невалидного архива.

Локальный запуск тестов:
```bash
./gradlew test
# в Windows: gradlew.bat test
```
> Если `curl` к `localhost:8000` возвращает пустой ответ `503` с заголовком `Proxy-Connection`, в shell задана переменная `HTTP_PROXY`. Для локальных запросов прокси нужно обойти: `export NO_PROXY=localhost,127.0.0.1`.



## 2. Язык предметной области
Одни и те же слова используются в API, README и коде.

| Термин | Значение |
|---|---|
| `assignment` | домашнее задание: `hw-1`, `hw-2` и так далее; регистр не важен |
| `submission` | факт отправки работы: кто, когда, на какое задание, номер попытки и ссылка на файл |
| `artifact` | сохранённый файл работы |
| `build report` | результат анализа: статус, список проверок с подробностями и вердикт `PASSED` / `REJECTED` |



## 3. Архитектура
```text
                         ┌──────────────────────────── docker network ──────────────────────────────┐
                         │                                                                          │
 client ──HTTP──► Kong API Gateway :8000                                                            │
 (student/teacher)  │  /api/submissions/**, /api/files/**, /api/store/health                        │
                    │  ───────────────► file-storing-service :8081 ──POST /analyses──┐              │
                    │                        │  ▲                                    ▼              │
                    │                        │  └───GET /files/{id}──── file-analysis-service :8082 │
                    │  /api/assignments/**, /api/reports/**, /api/analysis/health        ▲          │
                    │  ──────────────────────────────────────────────────────────────────┘          │
                    │                                                                               │
                    │volumes: storing-data (H2 db + artifacts)   analysis-data (H2 db with reports) │
                    └───────────────────────────────────────────────────────────────────────────────┘
```
### Как разделены обязанности

| Компонент | Ответственность | Какими данными владеет |
|---|---|---|
| **API Gateway** (Kong, `kong/kong.yml`) | Единая точка входа. Синхронно направляет пути `/api/...` в нужный сервис, убирает префикс, применяет тайм-ауты (connect 3 с), настраивает CORS для Swagger UI и возвращает JSON-ошибку, если сервис недоступен. Бизнес-логики здесь нет. | - |
| **Store** (`file-storing-service`) | Принимает загрузку, сохраняет **artifact** на диск, записывает **submission**: кто, когда, задание, попытка и ссылка на файл. Выдаёт файлы и записи. Сразу после сохранения синхронно запрашивает отчёт у Analyze и возвращает клиенту обе модели. | Таблицы `submissions`, `artifacts`; файлы артефактов |
| **Analyze** (`file-analysis-service`) | Скачивает артефакт из Store по id, выполняет проверки, сохраняет **build reports** и выдаёт их: по отчёту, студенту или заданию. Также формирует аналитику преподавателя и HTML-представления. | Таблица `reports` |

У каждого сервиса своя база данных - database-per-service. Общих таблиц нет, взаимодействие идёт только через REST.

Analyze хранит копию нужных метаданных отправки: студент, задание, попытка и время. Поэтому аналитика преподавателя продолжает работать, даже если Store выключен.



## 4. Маршруты API Gateway

| Путь на Gateway | Сервис | Путь внутри сервиса |
|---|---|---|
| `POST /api/submissions` | Store | `POST /submissions` |
| `GET /api/submissions[?student=&assignment=]` | Store | `GET /submissions` |
| `GET /api/submissions/{id}` | Store | `GET /submissions/{id}` |
| `POST /api/submissions/{id}/analyze` | Store | `POST /submissions/{id}/analyze` |
| `GET /api/files/{artifactId}` | Store | `GET /files/{artifactId}` |
| `GET /api/assignments` | Analyze | `GET /assignments` |
| `GET /api/assignments/{a}/report` | Analyze | `GET /assignments/{a}/report` |
| `GET /api/assignments/{a}/report/view`, `GET /api/assignments/view` | Analyze | HTML |
| `GET /api/reports[?student=&assignment=&submissionId=]` | Analyze | `GET /reports` |
| `GET /api/reports/{id}`, `GET /api/reports/{id}/view` | Analyze | JSON / HTML |
| `GET /api/store/health`, `GET /api/analysis/health` | Store / Analyze | `GET /health` |

`POST /analyses` сервиса Analyze внутренний: через Gateway он не публикуется.



## 5. Сквозной сценарий: приём работы

```text
Student        Kong Gateway        file-storing-service             file-analysis-service
   │ POST /api/submissions │                  │                                │
   │ (student, assignment, file)              │                                │
   │──────────────────────►│ POST /submissions│                                │
   │                       │─────────────────►│ 1. validate fields             │
   │                       │                  │ 2. save file → /data/artifacts/{artifactId}.bin, sha256
   │                       │                  │ 3. INSERT artifact + submission (attempt = N+1,
   │                       │                  │    analysisStatus = PENDING)   │
   │                       │                  │ 4. POST /analyses {submissionId, student,
   │                       │                  │    assignment, attempt, artifactId, ...}
   │                       │                  │───────────────────────────────►│
   │                       │                  │      5. GET /files/{artifactId}│
   │                       │                  │◄───────────────────────────────│
   │                       │                  │──────────── zip bytes ────────►│
   │                       │                  │                                │ 6. run checks
   │                       │                  │                                │ 7. save build report
   │                       │                  │◄──────── 201 build report ─────│
   │                       │                  │ 8. analysisStatus = COMPLETED  │
   │                       │◄─ 201 {submission, report}                        │
   │◄──────────────────────│                  │                                │
```

Все вызовы блокирующие: клиент получает ответ только после сохранения отчёта. Затем преподаватель вызывает `GET /api/assignments/hw-1/report`. Запрос проходит через Kong в Analyze, который группирует отчёты по студентам, берёт **последнюю попытку** каждого и возвращает статусы вместе с `allPassed`.
Сокращённый ответ на шаге 8:
```json
{
  "submission": { "submissionId": "...", "student": "Иванов", "assignment": "hw-1", "attempt": 1,
                  "submittedAt": "2026-12-13T12:00:00.123Z", "analysisStatus": "COMPLETED",
                  "artifact": { "artifactId": "...", "fileName": "hw-good.zip", "downloadUrl": "/api/files/..." } },
  "report": { "reportId": "...", "verdict": "PASSED", "passed": true, "summary": "Пройдено проверок: 9/9",
              "checks": [ { "name": "Файл gradlew.bat существует", "passed": true, "details": "найден '/gradlew.bat'" }, ... ] }
}
```
### Несколько попыток
Каждая отправка одного студента на одно задание получает следующий номер `attempt`. Все попытки и отчёты сохраняются: их можно получить через `GET /api/reports?assignment=hw-1&student=Петров`. В аналитике всегда используется последняя попытка.
### Визуализация
- `/api/assignments/view` - список заданий;
- `/api/assignments/{a}/report/view` - таблица «студент × проверка» с ✓/✗ и вердиктом последней попытки;
- `/api/reports/{id}/view` - карточка отправки: кто, когда, номер попытки, ссылка на артефакт, все проверки с подробностями и история попыток.



## 6. Что происходит при недоступности сервиса
Клиент не получает молчаливый сбой: у каждой ошибки есть JSON с кодом `error` и читаемым `message`. Тайм-ауты короткие (connect 3 с), поэтому выключенный сервис обнаруживается быстро.

| Ситуация | Что получает клиент | Данные |
|---|---|---|
| **Store выключен**, любой запрос к `/api/submissions` или `/api/files` | Kong возвращает **502/503/504** в зависимости от конкретного сбоя upstream; остановленный контейнер обычно даёт 504 примерно через 3 с. `post-function` в `kong/kong.yml` заменяет стандартное тело Kong на JSON с именем сервиса: `{"error":"SERVICE_UNAVAILABLE","service":"file-storing-service","message":"API Gateway не может связаться с file-storing-service: не ответил вовремя (сервис остановлен, запускается или перегружен). Запрос не обработан, повторите попытку позже.","gatewayStatus":504}` | Ничего не сохраняется |
| **Store выключен**, преподаватель запрашивает `/api/assignments/...` или `/api/reports/...` | Аналитика работает: у Analyze есть собственная копия данных. Не работают только ссылки на скачивание артефактов. | - |
| **Analyze выключен** во время отправки работы | Store уже сохранил файл и запись, поэтому возвращает **503** `ANALYSIS_SERVICE_UNAVAILABLE`: *"Файл сохранён (отправка ...), но отчёт о сборке НЕ создан: сервис file-analysis-service недоступен: не удалось определить хост ..."*. В теле есть сохранённый `submission` со статусом `analysisStatus: FAILED` и поле `retry: "POST /api/submissions/{id}/analyze"`. | Работа не теряется, причина сбоя остаётся в записи |
| Analyze вернул ошибку, например не смог скачать файл | **502** `ANALYSIS_FAILED` с сообщением нижестоящего сервиса. | Данные сохранены, повторный анализ возможен |
| **Analyze выключен**, преподаватель вызывает `/api/assignments/...` | Kong возвращает **502/503/504** с таким же JSON и `"service":"file-analysis-service"`. | - |
| Оба сервиса снова доступны | `POST /api/submissions/{id}/analyze` создаёт отчёт, статус становится `COMPLETED`. | - |

Проверить этот сценарий можно так:
```bash
docker compose stop file-analysis-service
curl -i -F student=Иванов -F assignment=hw-1 -F file=@examples/hw-good.zip http://localhost:8000/api/submissions
docker compose start file-analysis-service
curl -X POST http://localhost:8000/api/submissions/<submissionId>/analyze
```



## 7. Алгоритм проверки и почему он такой
Архив читается через `java.util.zip.ZipInputStream` **в памяти, без распаковки на диск**.
1. **Чтение содержимого.** Имена entries нормализуются: `\` заменяется на `/`, удаляется `./`. Entries с `..` (zip-slip), `__MACOSX/` и `.DS_Store` игнорируются. Реальный размер каждого файла измеряется чтением его байтов, потому что размеры в ZIP-заголовке могут отсутствовать или быть подделаны. Есть ограничения: 1 ГБ в распакованном виде и 100 000 entries - это защита от zip-бомб. Если файл не является ZIP или архив пустой, отчёт получает статус `INVALID_ARCHIVE` и вердикт `REJECTED`.
2. **Поиск корня проекта.** Студенты архивируют либо содержимое проекта, либо саму папку (`my-hw/settings.gradle.kts`). Корнем считается корень архива, если там есть `settings.gradle.kts` или `build.gradle.kts`. Иначе выбирается самая верхняя папка с `settings.gradle.kts`, поэтому вложенный `buildSrc/settings.gradle.kts` не принимается за корень. Если и его нет, используется единственная папка верхнего уровня.
3. **Выполнение проверок** относительно найденного корня. Каждая проверка выполняется отдельно, поэтому студент видит сразу все проблемы.

| № | Проверка |
|---|---|
| 1 | Архив является читаемым ZIP |
| 2 | Существует каталог `/src` |
| 3–8 | Существуют файлы `README1.md`, `settings.gradle.kts`, `gradlew`, `gradlew.bat`, `gradle.properties`, `build.gradle.kts` |
| 9 | Суммарный размер всех файлов внутри `src/` **больше** 1 КБ (1024 байта) |

4. **Вердикт.** `PASSED` выставляется только при успешном прохождении всех проверок, иначе - `REJECTED`. В `summary` выводится, например, `Пройдено проверок: 7/9`.
Почему проверка устроена именно так: перечисленные условия совпадают с требованиями задания, а анализ структуры архива быстрый (миллисекунды), детерминированный и **безопасный**. Код студента не запускается, поэтому проверку можно выполнить синхронно внутри HTTP-запроса. Настоящий `./gradlew build` потребовал бы песочницы, доступа к сети и нескольких минут на работу, что плохо сочетается с синхронным взаимодействием.
Сам анализатор - чистая функция `BuildAnalyzer`, покрытая unit-тестами.




## 8. Структура проекта
```text
build.gradle.kts, settings.gradle.kts, gradle/...   Gradle-сборка, корневой проект "Build"
buildSrc/                                          общий convention plugin для Kotlin/JVM
file-storing-service/                              микросервис Store (org.build.storing)
  Application.kt                                   сервер, маппинг ошибок (StatusPages)
  Routes.kt                                        /submissions, /files, /health
  SubmissionService.kt                             сценарий сохранения → анализа, повторный запуск
  SubmissionRepository.kt, ArtifactStorage.kt, AnalysisClient.kt
file-analysis-service/                             микросервис Analyze (org.build.analysis)
  BuildAnalyzer.kt                                 алгоритм проверки
  AnalysisService.kt, ReportRepository.kt, StoringClient.kt
  Routes.kt                                        /analyses, /reports, /assignments, /health
  HtmlViews.kt                                     HTML-визуализация
kong/kong.yml                                      декларативная конфигурация API Gateway
Dockerfile                                         общий образ для двух сервисов (build arg SERVICE)
docker-compose.yml                                 Gateway + 2 сервиса + Swagger UI
docs/openapi.yaml, docs/Build.postman_collection.json
examples/                                          примеры отправляемых работ
```




## 9. Конфигурация через переменные окружения

| Сервис | Переменная | Значение по умолчанию |
|---|---|---|
| Оба | `PORT` | 8081 / 8082 |
| Оба | `DB_URL` | `jdbc:h2:file:./data/<service>/db` |
| Оба | `PUBLIC_BASE_PATH`, префикс ссылок в ответах | `/api` |
| Store | `STORAGE_DIR` | `./data/storing/artifacts` |
| Store | `ANALYSIS_SERVICE_URL` | `http://localhost:8082` |
| Store | `MAX_UPLOAD_MB` | 50 |
| Analyze | `STORING_SERVICE_URL` | `http://localhost:8081` |

Без Docker сервисы запускаются отдельно:
```bash
./gradlew :file-storing-service:run
./gradlew :file-analysis-service:run
```
В этом режиме они обращаются друг к другу по `localhost:8081/8082`. Запросы нужно отправлять напрямую, без префикса `/api`.



## 10. Тесты
```bash
./gradlew test
```
Тесты проверяют в том числе алгоритм `BuildAnalyzer`: определение корня проекта, обязательные файлы и каталоги, размер исходников, невалидные архивы и итоговый вердикт.

## 11. Ограничения MVP
- Аутентификации нет: «студент» и «преподаватель» различаются только набором endpoints - отправка работы и аналитика.
- Принимаются только ZIP-архивы: `.zip` и `.jar`.
- Если Analyze был недоступен, до повторного запуска анализа преподаватель видит предыдущую проанализированную попытку.



## 12. Использование ИИ

Я решил сделать другое разбиение для этой домашки, т.е. на два сервиса вместо одного src. Но проверку "домашек" я решил сделать по своим предыдущим дз и объёму (как описано выше). ИИ помог реализовать основные классы сервисов, визуальную часть проекта. Также вносил вместе с ним правки в код, по типу количество попыток, выбор последней, запросы к сервисам. ИИ также помог сделать Docker, а также Postman и Swagger.