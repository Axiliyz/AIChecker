# BlindJudge — детектор AI-генерированного Scala-кода

Статический анализатор, определяющий вероятность того, что Scala-проект написан с помощью LLM (ChatGPT, Claude, Copilot и т.д.). Предназначен для преподавателей, проверяющих курсовые и лабораторные работы по Scala/ZIO.

## Что делает

BlindJudge анализирует Scala-репозиторий по **32 эвристическим правилам** на 4 уровнях детекции и выдаёт вероятность AI-генерации (0–100%) с пояснением и per-file breakdown.

**Пример вывода:**
```
AI score: 78%
Confidence: 72%
Explanation: Высокая вероятность AI-генерации. Ключевые маркеры: M-1.4 (95%), M-0.1 (90%), M-3.3 (85%).
Level scores: Lexical=0.65, Syntactic=0.82, Structural=0.71, Statistical=0.40
Markers:
  - M-1.4: Boot.scala:5 implicit val serviceLayer: ZLayer[...]
  - M-0.1: Main.scala:1 // ===========================================
  - M-3.3: UserService.scala: forks=3 supervision=0
```

## Требования

- **JDK 21+** (или GraalVM 21+)
- **SBT 1.9+**
- **Git** (опционально: для анализа git-истории. JGit используется для клонирования GitHub-репозиториев без системного git)

**Основные зависимости** (из `build.sbt`):

| Библиотека | Версия | Назначение |
|-----------|--------|------------|
| ZIO | 2.0.22 | Effect system, structured concurrency |
| zio-json | 0.6.2 | JSON-сериализация |
| Scalameta | 4.9.9 | AST-парсинг Scala-кода |
| JGit | 6.10.0 | Клонирование репозиториев, git metadata |
| Typesafe Config | 1.4.3 | HOCON конфигурация |
| cats-core | 2.12.0 | Writer Monad для накопления evidence в правилах |

## Быстрый старт

### Сборка

```bash
# Компиляция
sbt compile

# Сборка fat JAR
sbt assembly
# Результат: target/scala-3.3.6/blindjudge.jar
```

### Запуск

```bash
# Анализ локального проекта (Linux/macOS)
sbt "run --local-path /path/to/scala-project"

# Анализ локального проекта (Windows)
sbt "run --local-path C:/path/to/scala-project"

# Анализ GitHub-репозитория
sbt "run --repo-url https://github.com/owner/repo"

# Короткая форма (bare URL)
sbt "run https://github.com/owner/repo"

# JSON-вывод
sbt "run --local-path /path/to/project --json"

# HTML-отчёт (откроется в браузере, имя файла генерируется автоматически)
sbt "run --local-path /path/to/project --html"

# HTML-отчёт в конкретный файл
sbt "run --local-path /path/to/project --html report.html"
```

### Через fat JAR

```bash
# Linux/macOS
java -jar target/scala-3.3.6/blindjudge.jar --local-path /path/to/project --html

# Windows
java -jar target/scala-3.3.6/blindjudge.jar --local-path C:/path/to/project --html
```

### Batch-режим

Если передать директорию, содержащую подпапки с `.scala`-файлами, BlindJudge проанализирует каждую подпапку как отдельный проект. Удобно для проверки группы лабораторных работ:

```bash
sbt "run --local-path /path/to/submissions --html"
```

Batch HTML-отчёт включает сводную таблицу с сортировкой и поиском, детали по каждому проекту и экспорт в CSV.

### Тестирование

```bash
sbt test                         # Все тесты
sbt "testOnly *ScoreAggregator*" # Конкретный тест
```

## Архитектура

### Слои

```
Boot (entrypoint)
  └─ AIDetectionService (application)
       ├─ RepositoryMaterializer   ─┐
       ├─ RepositorySnapshotLoader  ├─ infrastructure
       ├─ ScalaMetaAnalyzer         │
       └─ MarkerRule[0..31]        ─┘
            └─ domain models (pure)
```

Проект следует **гексагональной архитектуре** (Ports & Adapters):

| Слой | Ответственность | Зависимости |
|------|-----------------|-------------|
| **domain** | Типы, ошибки, контракты (порты) | Нулевые (только stdlib + ZIO types) |
| **application** | Оркестрация анализа, скоринг | domain |
| **infrastructure** | Git, AST-парсинг, правила, конфигурация | domain, scalameta, jgit, typesafe-config |
| **Boot** | CLI, wiring, рендеринг | Всё |

### Pipeline анализа

```
Вход (URL / путь)
  → Материализация (clone или validate)
  → Snapshot (сбор .scala/.sc файлов, git metadata)
  → AST-парсинг (scalameta → ParsedScalaFile[])
  → Оценка правил (32 правила параллельно)
  → Агрегация скоров (weighted average по уровням)
  → Вывод (text / JSON / HTML)
```

## Система правил

32 правила сгруппированы в 4 уровня детекции. Каждый уровень вносит свою долю в итоговый скор:

| Уровень | Вес | Правил | Что детектирует | Примеры |
|---------|-----|--------|-----------------|---------|
| **Lexical** | 0.20 | 11 | Паттерны в тексте/комментариях | Section delimiters (`// ====`), комментарий перед каждым методом, placeholder-значения, UPPER_CASE константы, `import cats` в ZIO-проекте, прямое чтение `sys.env` при наличии `application.conf` |
| **Syntactic** | 0.25 | 11 | Конструкции языка | Scala 2 синтаксис в Scala 3 проекте (`implicit`, `extends App`), explicit `return`, `throw new`, `if (cond)` вместо `if cond` |
| **Structural** | 0.45 | 8 | Архитектурные паттерны | Trait:Impl = 1:2 (Live + Test), companion object с ZLayer + given + factory, dead абстракции, unused sealed subtypes, симметричные JSON-кодеки с неиспользуемым направлением, fork без supervision |
| **Statistical** | 0.10 | 2 | Статистические метрики | Энтропия идентификаторов, сжатая git-история (4+ коммита за 1 час) |

### Почему эти правила

AI-модели (GPT-4, Claude, Copilot) при генерации Scala-кода демонстрируют характерные паттерны:

- **Scala 2 идиомы в Scala 3 проекте** — модели обучены преимущественно на Scala 2 корпусе и генерируют `implicit`, `sealed abstract class`, `extends App`
- **Избыточное документирование** — комментарий перед каждым методом, нарративные step-by-step объяснения
- **Шаблонная структура** — одинаковая длина методов, одинаковый размер файлов, Live + Test реализация для каждого trait
- **Java-измы** — `throw new`, `return`, `final override`, `UPPER_CASE` константы
- **Scaffolding-мусор** — placeholder-значения (`example.com`), markdown в block-комментариях, unused sealed subtypes

### Конфигурация правил

Все правила настраиваются через `application.conf`:

```hocon
ai-detector {
  thresholds {
    likely-ai = 0.70   # Порог "высокая вероятность"
    ambiguous = 0.40    # Порог "требует проверки"
  }

  metrics {
    level-weights {
      lexical     = 0.20
      syntactic   = 0.25
      structural  = 0.45
      statistical = 0.10
    }

    rules {
      "M-1.4" { enabled = true, weight = 0.95 }  # Scala 2 syntax — высокий приоритет
      "M-4.4" { enabled = true, weight = 1.00 }  # Git temporal coherence — максимальный вес
      "M-0.4" { enabled = false }                 # Отключить placeholder detection
    }
  }
}
```

## Принятые технические решения

### Scala 3.3.6 + ZIO 2

**Почему**: ZIO даёт типизированные ошибки (`IO[DetectionError, A]`), structured concurrency для параллельного запуска правил (`ZIO.foreachPar`), и composable effects. Scala 3 — для opaque types, enums, extension methods.

**Альтернативы**:
- **cats-effect 3 + fs2** — более лёгкий, но нет typed error channel из коробки. Пришлось бы оборачивать в `EitherT` или использовать `MonadError`.
- **Kotlin + Arrow** — схожая функциональность, но Scala лучше подходит для анализа Scala-кода (scalameta — native Scala library).
- **Python + tree-sitter** — проще в разработке, но tree-sitter не имеет полноценного Scala-парсера с типами.

### Writer Monad для оценки правил

Каждое правило реализует `evaluatePure(context): WriterT[Option, Vector[String], Double]`:
- `None` — правило не сработало (silent)
- `Some((evidence, probability))` — правило сработало, накоплены доказательства

Это позволяет писать правила как чистые for-comprehension цепочки с `guard` (short-circuit) и `tell` (накопление evidence) без явных `if`/`else` и изменяемого состояния.

### Scalameta 4.9.9 для AST-анализа

**Почему**: единственная production-ready библиотека для парсинга Scala 3 в AST. Позволяет анализировать синтаксические конструкции (lambdas, match expressions, modifiers) на уровне дерева, а не регулярками.

**Альтернативы**:
- **Scalafix/SemanticDB** — даёт семантическую информацию (типы, symbols), но требует компиляции проекта. Для анализа студенческого кода, который может не компилироваться, это неприемлемо.
- **Regex-based** — не может различить `if` в коде и `if` в строковом литерале. Ненадёжно для синтаксических правил.

### JGit для git-операций

**Почему**: pure-Java реализация git. Не требует установленного `git` на машине, работает кроссплатформенно, API удобен для чтения метаданных.

**Альтернативы**:
- **Вызов `git` через Process** — зависимость от установленного git, парсинг stdout, проблемы на Windows.
- **GitHub API** — rate limits, требует токен, не работает для локальных репозиториев.

### Typesafe Config (HOCON)

**Почему**: стандарт де-факто в Scala-экосистеме. Поддерживает вложенные структуры, комментарии, переопределение через env-переменные.

**Альтернативы**:
- **zio-config** — type-safe derivation, но добавляет зависимость и усложняет для 6 полей конфига.
- **PureConfig** — более идиоматичный для case classes, но Scala 3 поддержка нестабильна в некоторых версиях.
- **YAML/TOML** — менее привычны для Scala-разработчиков, нет стандартной библиотеки.

### Heuristic-based подход (не ML)

**Почему**: детерминированность, интерпретируемость, нулевые зависимости от GPU/модели. Преподаватель видит конкретные маркеры и evidence, а не чёрный ящик с "87% AI". Правила можно настраивать под конкретный курс.

**Альтернативы**:
- **Fine-tuned classifier (BERT/GPT)** — потенциально точнее для текста, но: (a) не работает со структурой AST, (b) требует обучающую выборку AI vs human Scala-кода, (c) black box, (d) ресурсоёмкий.
- **Stylometry / n-gram анализ** — работает для натурального языка, но для кода с жёсткой синтаксической структурой менее эффективен.
- **Perplexity-based (GPTZero подход)** — требует доступ к языковой модели для inference, неприменимо offline.

### Fat JAR через sbt-assembly

**Почему**: единственный артефакт для деплоя. `java -jar blindjudge.jar` — минимальный порог входа для преподавателя.

**Альтернативы**:
- **GraalVM native-image** — быстрый старт (~100ms vs ~3s), но: сложности с reflection (scalameta, JGit), увеличивает время сборки.
- **Docker** — удобно для CI, но оверкилл для CLI-утилиты.
- **Coursier / Scala CLI** — удобная дистрибуция, но требует настройки публикации.

## Применённые функциональные паттерны

В проекте последовательно применяются концепции функционального программирования — каждая там, где она решает конкретную задачу, а не ради демонстрации.

### IO Monad — `ZIO[R, E, A]`

**Где**: все порты и сервисы: [AIDetectionPort.scala](src/main/scala/com/blindjudge/domain/ports/AIDetectionPort.scala), [RuleEnginePort.scala](src/main/scala/com/blindjudge/domain/ports/RuleEnginePort.scala), [RepositoryMaterializerPort.scala](src/main/scala/com/blindjudge/domain/ports/RepositoryMaterializerPort.scala), [Boot.scala](src/main/scala/com/blindjudge/Boot.scala).

```scala
// domain/ports/AIDetectionPort.scala
def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult]
```

**Зачем**: `IO[E, A]` — это «отложенное вычисление с типизированной ошибкой». Само по себе значение `IO[DetectionError, AIDetectionResult]` — это описание эффекта, не его запуск. Это даёт три свойства:
1. **Контроль над побочными эффектами** — клонирование репозитория, чтение файлов, запись HTML не «протекают» в чистую логику. Функция с сигнатурой `def score(ctx: AnalysisContext): Double` гарантированно не делает IO.
2. **Типизированные ошибки** — `DetectionError` в типе заставляет обработать ошибку явно; компилятор не даст проигнорировать.
3. **Structured concurrency** — `ZIO.foreachPar` запускает 32 правила параллельно; при ошибке одного остальные прерываются автоматически, без утечки потоков.

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| `throws` / исключения | Ошибка не в типе сигнатуры — компилятор не требует обработки, `DetectionError` становится скрытым контракт |
| `Try[A]` | Нет разделения типа ошибки и значения (`Try[A]` = `Success[A] | Failure[Throwable]`); ошибка всегда `Throwable`, нельзя выразить доменные ошибки |
| `Future[A]` | Запускается немедленно при создании — нет ленивости, нет referential transparency; ошибка опять `Throwable` |
| `Either[DetectionError, A]` | Нет эффектной системы: не выражает IO, нет параллелизма, нет structured concurrency |

---

### Reader Monad — `ZIO.serviceWith` / `ZLayer`

**Где**: [ScoreAggregator.scala](src/main/scala/com/blindjudge/application/service/ScoreAggregator.scala), [AIDetectionService.scala](src/main/scala/com/blindjudge/application/service/AIDetectionService.scala).

```scala
// application/service/ScoreAggregator.scala
def aggregate(...): ZIO[LevelWeightsConfig, Nothing, AIDetectionResult] =
  ZIO.serviceWith[LevelWeightsConfig] { levelWeights =>
    aggregatePure(rules, evaluations, thresholds, levelWeights, perFileResults)
  }
```

**Зачем**: Reader Monad — это функция `R => A`, завёрнутая в монаду. В ZIO роль Reader играет `R`-параметр: `ZIO[LevelWeightsConfig, ...]` означает «для вычисления нужен `LevelWeightsConfig`». `ZIO.serviceWith` = `Reader.ask`, `ZLayer.provide` = `Reader.run(env)`. Это позволяет:
- не «сверлить» конфиг через аргументы всех промежуточных функций;
- зависимости видны в типе, а не в документации;
- в тестах подставить другой `LevelWeightsConfig` через `ZLayer.succeed(testConfig)` без рефлексии.

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| Глобальный `object Config` | Неявная зависимость, невидимая в сигнатуре; сложно подменить в тестах; thread-safety под вопросом |
| Явный параметр во все функции | Signature pollution: каждая функция принимает `config: LevelWeightsConfig`, даже если сама не использует, а только передаёт дальше |
| `implicit config: LevelWeightsConfig` | Implicit scope в Scala 2 — запутанные правила разрешения; `given` в Scala 3 лучше, но всё равно не выражает «эффект» в возвращаемом типе |
| Spring/Guice DI | Reflection, runtime ошибки ("bean not found"), несовместимость с ZIO-стилем |

---

### Writer Monad — `WriterT[Option, Vector[String], Double]`

**Где**: [MarkerRule.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/MarkerRule.scala), [LexicalRules.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/LexicalRules.scala), [SyntacticRules.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/SyntacticRules.scala) и другие файлы правил.

```scala
// infrastructure/ai_detection/rules/MarkerRule.scala
type EvidenceWriter[A] = WriterT[Option, Vector[String], A]

// Сигнатура каждого правила
def evaluatePure(context: AnalysisContext): EvidenceWriter[Double]

// Примитивы для for-comprehension
val silent: EvidenceWriter[Double]         = WriterT(None)
def tell(msg: String): EvidenceWriter[Unit]    = WriterT(Some((Vector(msg), ())))
def guard(cond: Boolean): EvidenceWriter[Unit] = WriterT(Option.when(cond)((Vector.empty, ())))
```

**Зачем**: каждое правило детекции делает две вещи одновременно — вычисляет вероятность AI и накапливает строки-доказательства (evidence). Writer Monad кодирует это в типе: `WriterT[Option, Vector[String], Double]` = «может не сработать (`Option`) + накапливает лог (`Vector[String]`) + возвращает вероятность (`Double`)».

Вложенный `Option` как внешний функтор реализует short-circuit: при `guard(false)` вся цепочка немедленно становится `None` без вычисления хвоста. Это важно — правило «не сработало» семантически отличается от «сработало с вероятностью 0».

```scala
// Пример правила (LexicalRules.scala) — чистый for-comprehension
for
  _ <- MarkerRule.guard(probability > 0.0)
  _ <- evidence.traverse_(MarkerRule.tell)  // накопить все доказательства
yield probability
```

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| Изменяемый `ArrayBuffer` для evidence | Side effect в чистой функции; функция перестаёт быть referentially transparent; тесты зависят от порядка |
| Вернуть кортеж `(Double, Vector[String])` | Ручное накопление: каждый шаг должен сам конкатенировать логи предыдущих; нет монадической композиции |
| `ZIO` с `Ref[Vector[String]]` | Асинхронный overhead для вычисления, которое полностью чистое; правило лишается `evaluatePure` — нельзя тестировать без ZIO-runtime |
| Вернуть только `Double`, без evidence | Пользователь видит «78% AI», но не видит почему — теряется интерпретируемость, ради которой и строился heuristic-подход |

---

### State Monad — `StateT[Either[String, *], ParseState, A]`

**Где**: [CliArgs.scala](src/main/scala/com/blindjudge/CliArgs.scala).

```scala
// CliArgs.scala
private case class ParseState(json: Boolean, html: Option[String], source: Option[RepositorySource])
private type EitherStr[A] = Either[String, A]
private type Parser[A]    = StateT[EitherStr, ParseState, A]

private def setSource(source: RepositorySource): Parser[Unit] =
  StateT.modify(_.copy(source = Some(source)))

// Рекурсивный парсер аргументов
def parse(args: List[String]): Parser[Unit] = args match
  case Nil               => StateT.pure(())
  case "--json" :: rest  => StateT.modify(_.copy(json = true)).flatMap(_ => parse(rest))
  ...
```

**Зачем**: парсинг CLI-аргументов — это пошаговое накопление состояния (`ParseState`) с возможностью ошибки (дубль `--local-path`, невалидный GitHub URL, неизвестный флаг). State Monad выражает это явно в типе:
- `StateT[F, S, A]` = «функция `S => F[(S, A)]`» — берёт старое состояние, возвращает новое состояние и результат в контексте эффекта `F`
- `F = Either[String, *]` обеспечивает fail-fast: при первой ошибке парсинг прекращается
- Состояние не передаётся вручную — монада «нижет» его между шагами

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| `var state = ParseState(...)` + цикл | Изменяемое состояние; функция `parse` больше не чистая; сложнее тестировать |
| Рекурсия с явным параметром `parse(args, state)` | Работает, но монотонно: каждый шаг вручную передаёт обновлённое состояние; нет composability — шаги нельзя комбинировать через `flatMap` |
| Библиотека `scopt` / `picocli` | Внешняя зависимость ради ~5 флагов; CLI этого проекта прост и не требует reflection-based парсинга |
| `Either[String, ParseState]` без `StateT` | Пришлось бы вручную «вытаскивать» состояние из `Right`, передавать в следующий шаг, снова оборачивать — это и есть ручная реализация State Monad |

---

### Tagless Final — `BifunctorMonad[F[_, _]]`

**Где**: [domain/syntax/BifunctorMonad.scala](src/main/scala/com/blindjudge/domain/syntax/BifunctorMonad.scala), [infrastructure/syntax/ZioInstances.scala](src/main/scala/com/blindjudge/infrastructure/syntax/ZioInstances.scala).

```scala
// domain/syntax/BifunctorMonad.scala — абстракция в domain (без зависимости на ZIO)
trait BifunctorMonad[F[_, _]]:
  def pure[E, A](a: A): F[E, A]
  def flatMap[E, A, B](fa: F[E, A])(f: A => F[E, B]): F[E, B]
  def raiseError[E, A](e: E): F[E, A]
  def mapError[E1, E2, A](fa: F[E1, A])(f: E1 => E2): F[E2, A]

// infrastructure/syntax/ZioInstances.scala — конкретная реализация через given
given zioIsBifunctorMonad: BifunctorMonad[[E, A] =>> IO[E, A]] with
  def pure[E, A](a: A): IO[E, A]                                  = ZIO.succeed(a)
  def flatMap[E, A, B](fa: IO[E, A])(f: A => IO[E, B]): IO[E, B] = fa.flatMap(f)
  def raiseError[E, A](e: E): IO[E, A]                            = ZIO.fail(e)
```

**Зачем**: Tagless Final — паттерн, при котором эффект-тип `F[_, _]` остаётся абстрактным параметром. Domain-слой описывает, *что* нужно сделать (`pure`, `flatMap`, `raiseError`), не зная, *как* это реализовано. Конкретный эффект (ZIO) подставляется через `given`-instance в инфраструктуре.

Главное преимущество в этом проекте — тестируемость без ZIO-runtime: тесты на логику скоринга могут использовать `Either`-реализацию `BifunctorMonad`, которая синхронная и не требует `unsafeRun`.

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| Хардкодить `ZIO` в domain | Domain-слой прямо зависит от ZIO; нарушается гексагональная архитектура; тесты вынуждены поднимать ZIO-runtime |
| OOP Template Method (`abstract class` + `override`) | Наследование вместо параметричности; нельзя подставить разные эффекты без создания новой иерархии классов; связывание через extends, а не через тип |
| Free Monad | Мощнее, но значительно сложнее: интерпретаторы, `Coproduct` алгебр, дополнительный слой косвенности; для этой задачи избыточно |
| `cats-effect`'s `Async[F]` / `MonadError[F, E]` | Хороший вариант, но `Async[F]` — однопараметрический (`F[A]`), ошибка всегда `Throwable`; `BifunctorMonad[F[_, _]]` точнее выражает ZIO-семантику с типизированными ошибками |

---

### Implicit Evidence (IE) — `given` / type class instances

**Где**: [ZioInstances.scala](src/main/scala/com/blindjudge/infrastructure/syntax/ZioInstances.scala), [domain/syntax/Clampable.scala](src/main/scala/com/blindjudge/domain/syntax/Clampable.scala), [JsonCodecs.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/JsonCodecs.scala), [AppConfig.scala](src/main/scala/com/blindjudge/infrastructure/config/AppConfig.scala).

```scala
// domain/syntax/Clampable.scala — type class + given instance
trait Clampable[A]:
  def clamp(value: A, min: A, max: A): A

given Clampable[Double] with
  def clamp(value: Double, min: Double, max: Double): Double =
    math.max(min, math.min(max, value))

// JsonCodecs.scala — автовывод через given
given JsonEncoder[DetectedMarker]    = DeriveJsonEncoder.gen[DetectedMarker]
given JsonEncoder[AIDetectionResult] = DeriveJsonEncoder.gen[AIDetectionResult]
```

**Зачем**: Implicit Evidence — это доказательство на уровне типов, которое компилятор разрешает автоматически. Два применения в проекте:

1. **`Clampable[A]`** — ad-hoc полиморфизм: поведение «зажать значение в диапазон» задаётся отдельно от типа `Double`, без изменения его определения. Можно добавить `Clampable[Int]` не меняя ни `Int`, ни код, использующий `clamp`.

2. **`JsonEncoder[T]`** — автодеривация: компилятор синтезирует JSON-сериализатор для `AIDetectionResult` из сериализаторов его полей. Добавление поля в case class автоматически попадёт в JSON без ручных изменений.

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| Явная передача instance (`clamp(score, min, max)(using clampable)`) | Boilerplate: каждый вызов несёт `using`-параметр даже там, где instance единственный и очевидный |
| Наследование (`class MyScore extends Clampable`) | Тип и поведение связаны намертво; нельзя иметь два варианта `Clampable[Double]` для разных контекстов; нарушает Open/Closed |
| `match`/`instanceof`-диспетчеризация | Не расширяемо: добавление нового типа требует изменения `match`; компилятор не проверяет полноту |
| Jackson / Circe вместо zio-json `given` | Reflection-based (Jackson) или отдельные `Encoder`/`Decoder` файлы (Circe без derivation); больше boilerplate, чем `DeriveJsonEncoder.gen` |

---

### Cats — `WriterT`, `StateT`, `Validated`, `traverse_`

**Где**: [MarkerRule.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/MarkerRule.scala), [CliArgs.scala](src/main/scala/com/blindjudge/CliArgs.scala), [AppConfig.scala](src/main/scala/com/blindjudge/infrastructure/config/AppConfig.scala), все файлы правил.

```scala
// rules/*.scala — накопление evidence с traverse_
import cats.syntax.foldable.*
evidence.traverse_(MarkerRule.tell)  // tell для каждого элемента, не теряя short-circuit

// AppConfig.scala — аккумулирующая валидация конфига
import cats.data.{Validated, ValidatedNec}
import cats.syntax.apply.*
(validateWeights(lexical), validateWeights(syntactic), ...).mapN(LevelWeightsConfig.apply)
```

**Зачем**: Cats используется точечно — только там, где ZIO не предоставляет нужную абстракцию:

- **`WriterT` / `StateT`** — ZIO намеренно не включает монадные трансформеры (они плохо работают со structured concurrency). Cats предоставляет их для *чистых* вычислений, где ZIO не нужен.

- **`Validated[E, A]` vs `Either[E, A]`** — ключевое различие: `Either` — fail-fast (останавливается на первой ошибке), `Validated` — аккумулирующий (собирает все ошибки). При загрузке конфига нужно сообщить *обо всех* некорректных весах сразу, а не об одном. `ValidatedNec` = `Validated[NonEmptyChain[E], A]` — цепочка ошибок без потери первой.

- **`traverse_`** — `list.traverse_(f)` = «применить `f` к каждому элементу ради эффекта, результат выбросить». Семантически точнее `foreach` (который не монадический) и `map + sequence` (который материализует промежуточную коллекцию).

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| Scalaz вместо Cats | Дивергировал от стандартного Scala-экосистемы; меньше документации и поддержки; несовместимые type class иерархии |
| Самописный `WriterT` | Reinventing the wheel: `WriterT` в Cats проверен, покрыт тестами, имеет законы; самописный — источник subtle bag |
| `Either` вместо `Validated` для конфига | При ошибке первого поля конфига пользователь видит только её; исправляет — видит следующую; итерационный debugging вместо полного отчёта |
| `foreach` вместо `traverse_` | `foreach` выполняет side effects и не компонуется в монадическую цепочку; нельзя использовать внутри `WriterT` for-comprehension |

---

### Естественные преобразования — `BifunctorMonad` как мост между слоями

**Где**: [ZioInstances.scala](src/main/scala/com/blindjudge/infrastructure/syntax/ZioInstances.scala) реализует `BifunctorMonad` для `IO` — это NT от абстрактного `F[_, _]` к конкретному `IO[E, A]`.

**Зачем**: естественное преобразование (NT) в теории категорий — это морфизм между функторами `F ~> G`, который сохраняет структуру: `(α_A) ∘ F(f) = G(f) ∘ (α_A)`. В коде это выражается как функция `[A] => F[A] => G[A]`, полиморфная по `A`.

Здесь `given zioIsBifunctorMonad` — это именно NT: он устанавливает соответствие между операциями абстрактного `BifunctorMonad[F]` (определённого в domain) и их ZIO-реализациями, не зная ничего о конкретных типах `E` и `A`. Domain остаётся параметрическим по `F`, а инфраструктура подставляет конкретный эффект через `given`-механизм без изменения кода выше по стеку.

**Альтернативы и почему они хуже**:

| Подход | Проблема |
|--------|----------|
| Явные адаптеры для каждой операции | `wrapAnalyze(port: AIDetectionPort): ZIOAnalyzePort` — boilerplate для каждого метода; не масштабируется при добавлении операций |
| Хардкодить ZIO в domain | Domain-слой знает о ZIO; нарушение гексагональной архитектуры; нельзя подставить другой effect system |
| `cats.arrow.FunctionK` (`~>`) | Стандартный способ NT в Cats, но однопараметрический (`F[A] ~> G[A]`). `BifunctorMonad` — это NT для двухпараметрических функторов `F[E, A] ~> G[E, A]`, что точнее соответствует ZIO с типизированными ошибками |

---

## Формат вывода

### Text (по умолчанию)

Компактный текстовый вывод: общий скор, confidence, explanation, level scores, top-10 маркеров с evidence, per-file breakdown.

### JSON (`--json`)

Полная структура `AIDetectionResult` в JSON. Удобно для интеграции с другими инструментами:

```json
{
  "overallScore": 0.78,
  "levelScores": { "1": 0.65, "2": 0.82, "3": 0.71, "4": 0.40 },
  "markers": [
    { "id": "M-1.4", "name": "Scala 2 syntax inside Scala 3 codebase", "level": 2, "evidence": "Boot.scala:5 implicit", "weight": 0.95, "aiProbability": 0.95 }
  ],
  "confidence": 0.72,
  "explanation": "Высокая вероятность AI-генерации. Ключевые маркеры: M-1.4 (95%), M-0.1 (90%), M-3.3 (85%).",
  "perFileResults": [...]
}
```

### HTML (`--html`)

Интерактивный отчёт с Tailwind CSS:
- Summary card с крупным процентом и цветовой индикацией (красный/жёлтый/зелёный)
- Progress bars по уровням детекции
- Per-file breakdown с раскрываемым исходным кодом
- Подсветка "горячих строк" (строки, упомянутые в evidence)
- Batch-режим: сводная таблица с сортировкой, поиском, экспортом CSV

## Структура проекта

```text
src/main/scala/com/blindjudge/
├── Boot.scala                          # Entry point, CLI, рендеринг
├── CliArgs.scala                       # Парсер аргументов командной строки (State Monad)
├── application/service/
│   ├── AIDetectionService.scala        # Оркестратор анализа
│   └── ScoreAggregator.scala           # Формулы взвешенного скоринга
├── domain/
│   ├── config/Configs.scala            # AppConfig, ThresholdConfig, LevelWeightsConfig
│   ├── error/DetectionError.scala      # Sealed hierarchy ошибок
│   ├── model/                          # Типы: AIDetectionResult, DetectedMarker, DetectionLevel, ...
│   └── ports/                          # Контракты: AIDetectionPort, RuleEnginePort, ...
└── infrastructure/
    ├── ai_detection/
    │   ├── analysis/                   # ScalaMetaAnalyzer, TreeTraversal, ParsedScalaFile
    │   ├── git/                        # RepositoryMaterializer, SnapshotLoader, GitMetadataReader
    │   ├── rules/                      # 32 правила (LexicalRules, SyntacticRules, …, RuleCatalog)
    │   ├── RuleEngineAdapter.scala     # Запуск правил параллельно через ZIO
    │   └── JsonCodecs.scala            # zio-json encoders
    ├── config/AppConfigLoader.scala    # Загрузка HOCON → AppConfig
    └── report/
        ├── TextReportRenderer.scala    # Text / JSON вывод
        └── HtmlReportRenderer.scala    # HTML-отчёт с Tailwind CSS

src/test/scala/com/blindjudge/         # Тесты: ZIO Test + ScalaCheck
```

## Ограничения

- Анализ только Scala-кода (`.scala`, `.sc`). Не работает с Java, Kotlin, Python.
- Heuristic-based — возможны false positives (код опытного разработчика с "идеальным" стилем) и false negatives (AI-код, отредактированный вручную).
- Не анализирует семантику на уровне типов (нет компиляции/SemanticDB).
- Git-анализ работает только при наличии `.git` директории.
- HTML-отчёты загружают Tailwind CSS с CDN (нужен интернет).

## Лицензия

Курсовой проект. Используется в академических целях.
