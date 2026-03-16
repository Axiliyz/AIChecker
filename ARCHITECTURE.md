# BlindJudge: Onion Architecture

Документация архитектуры модуля `onionRewrite` — системы автоматической проверки лабораторных работ студентов.

## Обзор архитектуры

Проект использует **Onion Architecture** (луковичную архитектуру), где зависимости направлены от внешних слоёв к центру. Центральный слой (Domain) не зависит ни от чего, а внешние слои реализуют абстракции, определённые во внутренних.

```mermaid
graph TB
    subgraph presentation [Presentation Layer]
        TG[Telegram Bot]
        HTTP[HTTP API]
        CLI[CLI]
    end
    
    subgraph application [Application Layer]
        SS[SubmissionService]
        StS[StudentService]
        CO[CheckOrchestrator]
        CR[CourseRegistry]
    end
    
    subgraph infrastructure [Infrastructure Layer]
        Git[JGitRepositoryAdapter]
        PG[PostgresRepositories]
        MEM[InMemoryRepositories]
        CS[CheckSystemAdapter]
        TD[FileTestDataLoader]
    end
    
    subgraph domain [Domain Layer]
        Model[model]
        DSL[dsl]
        Ports[ports]
        Errors[error]
    end
    
    presentation --> application
    application --> domain
    infrastructure --> domain
    presentation -.-> infrastructure
```

## Структура директорий

```
onionRewrite/
├── Boot.scala                 # Точка входа, сборка слоёв
├── domain/                    # Центральный слой - бизнес-логика
│   ├── model/                 # Доменные сущности
│   ├── dsl/                   # DSL для определения курсов
│   ├── error/                 # Типизированные ошибки
│   └── ports/                 # Абстрактные интерфейсы (порты)
├── application/               # Сервисы приложения
├── infrastructure/            # Реализации портов
│   ├── git/                   # Работа с Git
│   ├── persistence/           # Хранение данных
│   ├── checksystems/          # Системы проверок
│   └── testdata/              # Загрузка тестовых данных
├── presentation/              # Адаптеры для внешнего мира
│   ├── telegram/              # Telegram бот
│   ├── http/                  # REST API
│   └── cli/                   # Командная строка
└── courses/                   # Определения курсов
```

---

## Domain Layer

Центральный слой, не имеющий зависимостей на внешние библиотеки (кроме ZIO для эффектов). Определяет бизнес-логику и контракты.

### model/ — Доменные сущности

| Файл | Описание |
|------|----------|
| `Student.scala` | Студент с `StudentId`, именем и опциональным Telegram ID |
| `Submission.scala` | Отправка работы: ссылка на репозиторий, статус, время |
| `CheckResult.scala` | Результат проверки: тип, статус (Passed/Failed/Error), сообщение |
| `WorkId.scala` | Идентификатор работы: курс + название + вариант |

**Пример: Submission**
```scala
case class Submission(
  id: SubmissionId,
  studentId: StudentId,
  workId: WorkId,
  repositoryUri: String,
  status: SubmissionStatus,  // Pending | InProgress | Completed | Failed
  submittedAt: Instant,
  completedAt: Option[Instant]
)
```

### dsl/ — DSL для определения курсов

Scala DSL для декларативного описания курсов и проверок:

| Файл | Описание |
|------|----------|
| `CourseDefinition.scala` | Базовый trait для определения курса |
| `WorkDefinition.scala` | Определение лабораторной работы с проверками |
| `CheckConfig.scala` | Конфигурация проверок (FileExists, SbtCompiles, IOCheck и т.д.) |
| `TestData.scala` | Тестовые данные для IO-проверок |

**Доступные проверки (CheckConfig):**
- `FileExists(path)` — проверка наличия файла
- `SbtCompiles` — компиляция SBT-проекта
- `SbtTests` — запуск тестов
- `ScalafmtCheck` — проверка форматирования
- `IOCheck(testData)` — проверка входов/выходов программы
- `CustomCommand(cmd, args, exitCode)` — произвольная команда

### error/ — Типизированные ошибки

`DomainError` — sealed trait иерархия всех ошибок домена:

```scala
sealed trait DomainError:
  def message: String

// Категории ошибок:
sealed trait GitError extends DomainError
sealed trait ValidationError extends DomainError  
sealed trait PersistenceError extends DomainError
sealed trait CheckError extends DomainError
```

### ports/ — Порты (абстрактные интерфейсы)

Порты определяют контракты для внешних систем. Реализации находятся в Infrastructure слое.

| Порт | Описание |
|------|----------|
| `GitPort` | Клонирование и обновление Git-репозиториев |
| `CheckSystemPort` | Выполнение проверок кода |
| `TestDataPort` | Загрузка тестовых данных |
| `StudentRepository` | CRUD для студентов |
| `SubmissionRepository` | CRUD для отправок работ |
| `CheckResultRepository` | Хранение результатов проверок |

**Пример: GitPort**
```scala
trait GitPort:
  def obtainRepository(uri: String): IO[DomainError, RepoHandle]
  def checkAvailability(uri: String): UIO[Boolean]
```

---

## Application Layer

Сервисы приложения, реализующие use cases. Зависят только от Domain Layer.

### Сервисы

| Сервис | Назначение |
|--------|------------|
| `StudentService` | Регистрация студентов, поиск по Telegram ID |
| `SubmissionService` | Приём работ, получение статуса и результатов |
| `CheckOrchestrator` | Запуск всех проверок для работы |
| `CourseRegistry` | Реестр курсов, поиск работ |

### CheckOrchestrator — ключевой сервис

Оркестрирует процесс проверки:

```mermaid
sequenceDiagram
    participant SS as SubmissionService
    participant CO as CheckOrchestrator
    participant Git as GitPort
    participant CS as CheckSystemPort
    participant Repo as Repositories

    SS->>CO: runChecks(submission, work)
    CO->>Repo: update status → InProgress
    CO->>Git: obtainRepository(uri)
    Git-->>CO: RepoHandle
    
    loop For each check in work.checks
        CO->>CS: execute(repoPath, checkConfig)
        CS-->>CO: CheckExecutionResult
    end
    
    CO->>Repo: saveAll(checkResults)
    CO->>Repo: update status → Completed/Failed
    CO-->>SS: List[CheckResult]
```

---

## Infrastructure Layer

Реализации портов. Зависит от Domain Layer, реализует его интерфейсы.

### git/ — Работа с Git

`JGitRepositoryAdapter` использует JGit для:
- Клонирования репозиториев
- Pull существующих
- Парсинга GitHub/GitLab URI

```scala
case class JGitRepositoryAdapter(dataDir: Path) extends GitPort
```

### persistence/ — Хранение данных

| Файл | Описание |
|------|----------|
| `PostgresStudentRepository` | PostgreSQL реализация через Quill |
| `PostgresSubmissionRepository` | PostgreSQL реализация |
| `PostgresCheckResultRepository` | PostgreSQL реализация |
| `InMemoryRepositories` | In-memory реализации для тестирования |
| `DatabaseSchema` | SQL схема базы данных |

### checksystems/ — Системы проверок

`CheckSystemAdapter` — диспетчер, направляющий запросы к конкретным реализациям:

| Проверка | Реализация |
|----------|------------|
| FileExists | `FileExistenceCheck` |
| SbtCompiles | `SbtCompileCheck` |
| SbtTests | `SbtTestCheck` |
| ScalafmtCheck | `ScalafmtCheckImpl` |
| IOCheck | `IOCheckImpl` |
| CustomCommand | `CustomCommandCheck` |

### testdata/ — Тестовые данные

`FileTestDataLoader` загружает тестовые данные из файловой системы:
```
testdata/fp/lab1/
  test1_input.txt
  test1_expected.txt
  test2_input.txt
  test2_expected.txt
```

---

## Presentation Layer

Адаптеры для взаимодействия с внешним миром. Зависят от Application Layer.

### telegram/ — Telegram бот

| Файл | Описание |
|------|----------|
| `TelegramAdapter` | Обработка команд, long polling |
| `TelegramClient` | HTTP-клиент для Telegram Bot API |
| `TelegramCommandParser` | Парсинг команд (/submit, /status и т.д.) |
| `TelegramModels` | JSON модели Telegram API |

**Команды бота:**
- `/start`, `/help` — справка
- `/courses` — список курсов
- `/works <курс>` — список работ курса
- `/submit <курс> <работа> <repo_url>` — отправить работу
- `/status <submission_id>` — статус проверки

### http/ — REST API

| Файл | Описание |
|------|----------|
| `HttpServer` | ZIO HTTP сервер |
| `HttpRoutes` | Маршруты API |
| `HttpModels` | JSON модели |

### cli/ — Командная строка

`CliAdapter` — интерфейс командной строки для локальной проверки.

---

## Courses — Определения курсов

Курсы определяются через Scala DSL, наследуя `CourseDefinition`:

```scala
object FunctionalProgramming extends CourseDefinition:
  val courseId = "fp"
  val courseName = "Функциональное программирование"
  
  val lab1 = work("lab1", "Рекурсия")
    .describedAs("Реализация рекурсивных функций")
    .withChecks(
      FileExists("build.sbt"),
      SbtCompiles,
      ioCheck(
        "5" -> "120",      // factorial(5) = 120
        "0" -> "1"         // factorial(0) = 1
      )
    )
    .build
  
  override def works = List(lab1, lab2, lab3, lab4, lab5)
```

---

## Boot — Точка входа

`Boot.scala` — главная точка входа, собирающая все слои через ZIO Layers:

```scala
object Boot extends ZIOAppDefault:
  override def run =
    args.headOption match
      case Some("telegram") => runTelegramBot
      case Some("http")     => runHttpServer
      case Some("cli")      => runCli
      case _                => printUsage
```

### Режимы запуска

| Команда | Описание |
|---------|----------|
| `sbt "run telegram"` | Запуск Telegram бота |
| `sbt "run http"` | Запуск HTTP сервера |
| `sbt "run cli"` | Запуск CLI |

### Сборка слоёв

Для Telegram бота создаются:
1. HTTP backend (STTP)
2. TelegramClient
3. In-memory или PostgreSQL репозитории
4. Infrastructure адаптеры (Git, CheckSystem, TestData)
5. Application сервисы
6. TelegramAdapter

---

## Поток данных

```mermaid
flowchart LR
    Student[Студент] -->|/submit| TG[Telegram Bot]
    TG -->|SubmitWorkCommand| SS[SubmissionService]
    SS -->|findWork| CR[CourseRegistry]
    SS -->|save| SR[SubmissionRepository]
    SS -->|runChecks| CO[CheckOrchestrator]
    CO -->|obtainRepository| Git[GitPort]
    CO -->|execute| CS[CheckSystemPort]
    CS -->|loadTestData| TD[TestDataPort]
    CO -->|saveAll| RR[CheckResultRepository]
    TG -->|response| Student
```

---

## Принципы архитектуры

1. **Dependency Inversion** — внутренние слои определяют интерфейсы (ports), внешние их реализуют
2. **Независимость Domain** — бизнес-логика не зависит от фреймворков и БД
3. **Тестируемость** — легко подменить реализации (InMemory вместо PostgreSQL)
4. **Расширяемость** — новые проверки добавляются в Infrastructure без изменения Domain
5. **ZIO Layers** — управление зависимостями через ZIO Layer system
