# BlindJudge

Статический анализатор, который оценивает, насколько вероятно, что Scala-проект написан с помощью LLM (ChatGPT, Claude, Copilot и т.п.). Сделан для преподавателей, которые проверяют курсовые и лабораторные по Scala/ZIO.

## Что делает

BlindJudge прогоняет Scala-репозиторий через 32 эвристических правила на четырёх уровнях и выдаёт вероятность AI-генерации от 0 до 100% с пояснением и разбивкой по файлам.

Пример вывода:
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

- JDK 21+ (или GraalVM 21+)
- SBT 1.9+
- Git не обязателен: GitHub-репозитории клонируются через JGit

Основные зависимости из `build.sbt`:

| Библиотека | Версия | Зачем |
|-----------|--------|-------|
| ZIO | 2.0.22 | эффекты, параллельный запуск правил |
| zio-json | 0.6.2 | JSON-вывод |
| Scalameta | 4.9.9 | разбор Scala-кода в AST |
| JGit | 6.10.0 | клонирование и метаданные git |
| Typesafe Config | 1.4.3 | конфигурация в HOCON |
| cats-core | 2.12.0 | `WriterT`, `StateT`, `Validated` |

## Сборка и запуск

```bash
# Компиляция
sbt compile

# Сборка fat JAR
sbt assembly
# Результат: target/scala-3.3.6/blindjudge.jar
```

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

Через fat JAR:

```bash
# Linux/macOS
java -jar target/scala-3.3.6/blindjudge.jar --local-path /path/to/project --html

# Windows
java -jar target/scala-3.3.6/blindjudge.jar --local-path C:/path/to/project --html
```

### Проверка группы работ

Если в папке нет `build.sbt`, но есть подпапки со Scala-кодом, каждая подпапка считается отдельной работой. Скрытые папки (`.git`, `.idea` и т.п.) и папки без `.scala`-файлов пропускаются.

```bash
sbt "run --local-path /path/to/submissions --html"
```

В HTML-отчёте будет сводная таблица с сортировкой и поиском, подробности по каждой работе и экспорт в CSV.

### Тесты

```bash
sbt test                         # Все тесты
sbt "testOnly *ScoreAggregator*" # Конкретный тест
```

## Архитектура

```
Boot (entrypoint)
  └─ AIDetectionService (application)
       ├─ RepositoryMaterializer   ─┐
       ├─ RepositorySnapshotLoader  ├─ infrastructure
       ├─ ScalaMetaAnalyzer         │
       └─ MarkerRule[0..31]        ─┘
            └─ domain models (pure)
```

Проект построен по гексагональной архитектуре (порты и адаптеры):

| Слой | За что отвечает | От чего зависит |
|------|-----------------|-----------------|
| domain | типы, ошибки, контракты (порты) | только stdlib и типы ZIO |
| application | оркестрация анализа, подсчёт оценки | domain |
| infrastructure | git, разбор AST, правила, конфигурация | domain, scalameta, jgit, typesafe-config |
| Boot | CLI, сборка зависимостей, отчёты | всё |

Анализ проходит так:

```
Вход (URL / путь)
  → Материализация (clone или validate)
  → Snapshot (сбор .scala/.sc файлов, git metadata)
  → AST-парсинг (scalameta → ParsedScalaFile[])
  → Оценка правил (32 правила параллельно)
  → Агрегация скоров (weighted average по уровням)
  → Вывод (text / JSON / HTML)
```

## Правила

32 правила разбиты на четыре уровня, у каждого свой вес в итоговой оценке:

| Уровень | Вес | Правил | Что ищет | Примеры |
|---------|-----|--------|----------|---------|
| Lexical | 0.20 | 11 | приметы в тексте и комментариях | разделители `// ====`, комментарий перед каждым методом, значения-заглушки, константы в UPPER_CASE, `import cats` в ZIO-проекте, чтение `sys.env` при наличии `application.conf` |
| Syntactic | 0.25 | 11 | конструкции языка | синтаксис Scala 2 в проекте на Scala 3 (`implicit`, `extends App`), явный `return`, `throw new`, `if (cond)` вместо `if cond` |
| Structural | 0.45 | 8 | устройство кода | пары Live + Test для каждого trait, companion object с ZLayer, given и фабрикой, неиспользуемые абстракции и sealed-подтипы, JSON-кодеки в обе стороны при использовании одной, fork без supervision |
| Statistical | 0.10 | 2 | статистика | энтропия идентификаторов, сжатая git-история (4+ коммита за час) |

Правила выбраны по тому, как модели обычно пишут Scala. Они учились в основном на коде Scala 2, поэтому вставляют `implicit`, `sealed abstract class` и `extends App` даже в проект на Scala 3. Они комментируют каждый метод и расписывают шаги, делают методы и файлы одинаковой длины, добавляют Test-реализацию к каждому trait. Встречаются привычки из Java (`throw new`, `return`, `final override`, константы в UPPER_CASE) и остатки заготовок: `example.com`, markdown в блочных комментариях, неиспользуемые sealed-подтипы.

Правила настраиваются в `application.conf`:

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

## Технические решения

Scala 3.3.6 и ZIO 2. ZIO даёт типизированные ошибки (`IO[DetectionError, A]`) и параллельный запуск правил через `ZIO.foreachPar`, Scala 3 нужна ради opaque types, enums и extension methods. У cats-effect нет типизированного канала ошибок из коробки, пришлось бы оборачивать всё в `EitherT`. Kotlin с Arrow умеет похожее, но для разбора Scala-кода удобнее сам Scala со scalameta. У tree-sitter нет полноценного парсера Scala.

Scalameta 4.9.9 разбирает Scala 3 в AST, поэтому правила смотрят на дерево, а не на текст: регулярное выражение не отличит `if` в коде от `if` в строке. Scalafix и SemanticDB дали бы типы, но требуют, чтобы проект компилировался, а студенческий код компилируется не всегда.

JGit работает без установленного `git` и одинаково на всех ОС. Вызов `git` через процесс зависит от окружения и требует разбирать stdout, а GitHub API упирается в лимиты, требует токен и не видит локальные репозитории.

Typesafe Config (HOCON) привычен в экосистеме Scala, поддерживает вложенность, комментарии и переопределение через переменные окружения. zio-config для шести полей избыточен, а у PureConfig поддержка Scala 3 в некоторых версиях нестабильна.

Эвристики вместо ML дают детерминированный и объяснимый результат без GPU и модели: преподаватель видит конкретные маркеры и строки, на которых они сработали, и может настроить правила под свой курс. Дообученный классификатор не видит структуру AST, требует размеченной выборки и остаётся чёрным ящиком. Стилометрия хуже работает на коде с жёстким синтаксисом, а оценка по perplexity требует доступа к языковой модели.

Fat JAR через sbt-assembly даёт один файл: преподавателю достаточно `java -jar blindjudge.jar`. GraalVM native-image стартует быстрее (около 100 мс против 3 с), но плохо дружит с рефлексией в scalameta и JGit и долго собирается. Docker для CLI-утилиты избыточен.

## Функциональные паттерны

### IO-монада: `ZIO[R, E, A]`

Где: [AIDetectionPort.scala](src/main/scala/com/blindjudge/domain/ports/AIDetectionPort.scala), [RuleEnginePort.scala](src/main/scala/com/blindjudge/domain/ports/RuleEnginePort.scala), [RepositoryMaterializerPort.scala](src/main/scala/com/blindjudge/domain/ports/RepositoryMaterializerPort.scala), [Boot.scala](src/main/scala/com/blindjudge/Boot.scala).

```scala
// domain/ports/AIDetectionPort.scala
def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult]
```

Значение `IO[DetectionError, AIDetectionResult]` описывает вычисление, но не запускает его. Клонирование, чтение файлов и запись HTML остаются в эффектах, и функция с сигнатурой `def score(ctx: AnalysisContext): Double` точно не делает ввода-вывода. `DetectionError` в типе заставляет обработать ошибку явно. `ZIO.foreachPar` запускает правила параллельно и при сбое одного прерывает остальные без утечки потоков.

Исключения прячут ошибку от компилятора. `Try` и `Future` сводят любую ошибку к `Throwable`, а `Future` к тому же запускается сразу при создании. `Either` не умеет ни ввод-вывод, ни параллельность.

### Reader-монада: `ZIO.serviceWith` и `ZLayer`

Где: [ScoreAggregator.scala](src/main/scala/com/blindjudge/application/service/ScoreAggregator.scala), [AIDetectionService.scala](src/main/scala/com/blindjudge/application/service/AIDetectionService.scala).

```scala
// application/service/ScoreAggregator.scala
def aggregate(...): ZIO[LevelWeightsConfig, Nothing, AIDetectionResult] =
  ZIO.serviceWith[LevelWeightsConfig] { levelWeights =>
    aggregatePure(rules, evaluations, thresholds, levelWeights, perFileResults)
  }
```

Reader в ZIO играет параметр `R`: `ZIO[LevelWeightsConfig, ...]` значит, что для вычисления нужен `LevelWeightsConfig`. `ZIO.serviceWith` соответствует `Reader.ask`, а `ZLayer.provide` соответствует `Reader.run(env)`. Конфиг не приходится протаскивать через аргументы промежуточных функций, зависимость видна в типе, а в тестах её подменяет `ZLayer.succeed(testConfig)`.

Глобальный `object Config` не виден в сигнатуре и плохо подменяется в тестах. Явный параметр засоряет сигнатуры функций, которые конфиг только передают дальше. `given` не отражает зависимость в возвращаемом типе, а DI-контейнеры вроде Spring и Guice держатся на рефлексии и падают во время выполнения.

### Writer-монада: `WriterT[Option, Vector[String], Double]`

Где: [MarkerRule.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/MarkerRule.scala), [LexicalRules.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/LexicalRules.scala), [SyntacticRules.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/SyntacticRules.scala) и другие файлы правил.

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

Правило одновременно считает вероятность и собирает строки-доказательства. Тип это и выражает: `Option` означает, что правило может не сработать, `Vector[String]` накапливает доказательства, `Double` хранит вероятность. При `guard(false)` вся цепочка сразу становится `None`, и «не сработало» не путается со «сработало с вероятностью 0».

```scala
// Пример правила (LexicalRules.scala) — чистый for-comprehension
for
  _ <- MarkerRule.guard(probability > 0.0)
  _ <- evidence.traverse_(MarkerRule.tell)  // накопить все доказательства
yield probability
```

Изменяемый буфер сделал бы правило нечистым. С кортежем `(Double, Vector[String])` каждый шаг склеивал бы журнал вручную. `Ref` внутри ZIO добавил бы асинхронность чистому вычислению и потребовал бы runtime в тестах. Без доказательств пользователь увидел бы «78% AI» без объяснения причин.

### State-монада: `StateT[Either[String, *], ParseState, A]`

Где: [CliArgs.scala](src/main/scala/com/blindjudge/CliArgs.scala).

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

Разбор аргументов шаг за шагом накапливает `ParseState` и может упасть на повторном `--local-path`, неверном URL или незнакомом флаге. `StateT[F, S, A]` по сути функция `S => F[(S, A)]`, а `Either` прекращает разбор на первой ошибке. Состояние передаётся между шагами без ручной работы.

Цикл с `var` делает функцию нечистой. Рекурсия с явным параметром состояния работает, но каждый шаг передаёт его вручную. Ради пяти флагов не стоит тянуть `scopt` или `picocli`, а `Either[String, ParseState]` без `StateT` превращается в ручную реализацию той же State-монады.

### Tagless Final: `BifunctorMonad[F[_, _]]`

Где: [BifunctorMonad.scala](src/main/scala/com/blindjudge/domain/syntax/BifunctorMonad.scala), [ZioInstances.scala](src/main/scala/com/blindjudge/infrastructure/syntax/ZioInstances.scala).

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

Тип эффекта `F[_, _]` остаётся параметром: domain описывает операции, не зная их реализации, а ZIO подставляется через `given` в инфраструктуре. Логику подсчёта можно тестировать на синхронной реализации через `Either`, без ZIO runtime.

Если зашить ZIO в domain, слой начнёт зависеть от библиотеки эффектов. Template Method через наследование не позволяет подставлять разные эффекты. Free Monad для этой задачи слишком сложен, а `MonadError[F, E]` из cats-effect однопараметрический и хуже передаёт типизированные ошибки ZIO.

### Type classes и `given`

Где: [ZioInstances.scala](src/main/scala/com/blindjudge/infrastructure/syntax/ZioInstances.scala), [Clampable.scala](src/main/scala/com/blindjudge/domain/syntax/Clampable.scala), [JsonCodecs.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/JsonCodecs.scala), [AppConfig.scala](src/main/scala/com/blindjudge/infrastructure/config/AppConfig.scala).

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

`Clampable[A]` задаёт поведение отдельно от типа: `Clampable[Int]` можно добавить, не меняя ни `Int`, ни код, который вызывает `clamp`. `JsonEncoder[T]` компилятор выводит из кодеков полей, так что новое поле в case class само попадёт в JSON.

Передавать экземпляр явно через `using` в каждом вызове многословно. Наследование намертво связывает тип с поведением, `match` по типам не расширяется без правки, а Jackson работает на рефлексии.

### Cats: `WriterT`, `StateT`, `Validated`, `traverse_`

Где: [MarkerRule.scala](src/main/scala/com/blindjudge/infrastructure/ai_detection/rules/MarkerRule.scala), [CliArgs.scala](src/main/scala/com/blindjudge/CliArgs.scala), [AppConfig.scala](src/main/scala/com/blindjudge/infrastructure/config/AppConfig.scala), файлы правил.

```scala
// rules/*.scala — накопление evidence с traverse_
import cats.syntax.foldable.*
evidence.traverse_(MarkerRule.tell)  // tell для каждого элемента, не теряя short-circuit

// AppConfig.scala — аккумулирующая валидация конфига
import cats.data.{Validated, ValidatedNec}
import cats.syntax.apply.*
(validateWeights(lexical), validateWeights(syntactic), ...).mapN(LevelWeightsConfig.apply)
```

Cats используется там, где у ZIO нет нужной абстракции. Трансформеров монад в ZIO нет намеренно, а для чистых вычислений они удобны. `Validated` в отличие от `Either` собирает все ошибки сразу, поэтому при загрузке конфига пользователь видит все неверные веса, а не по одному за запуск. `traverse_` применяет функцию к каждому элементу ради эффекта и встраивается в for-comprehension внутри `WriterT`, чего не умеет `foreach`.

### `BifunctorMonad` как естественное преобразование

Где: [ZioInstances.scala](src/main/scala/com/blindjudge/infrastructure/syntax/ZioInstances.scala).

Естественное преобразование `F ~> G` сохраняет структуру: `(α_A) ∘ F(f) = G(f) ∘ (α_A)`, а в коде это полиморфная функция `[A] => F[A] => G[A]`. `given zioIsBifunctorMonad` сопоставляет операции абстрактного `BifunctorMonad[F]` с их реализацией на ZIO, ничего не зная о конкретных `E` и `A`. `cats.arrow.FunctionK` работает только с однопараметрическими типами, а здесь нужен двухпараметрический `F[E, A] ~> G[E, A]`.

## Форматы вывода

Текст (по умолчанию): общая оценка, уверенность, пояснение, оценки по уровням, до 10 маркеров с доказательствами и разбивка по файлам.

JSON (`--json`): полная структура `AIDetectionResult`, удобно для интеграции с другими инструментами.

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

HTML (`--html`): итоговый процент с цветом по уровню риска, полосы по уровням детекции, разбивка по файлам с раскрывающимся исходным кодом и подсветкой строк, на которых сработали правила. Для группы работ добавляются сводная таблица с сортировкой, поиск и экспорт в CSV. Стили встроены в файл, отчёт открывается без интернета.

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
        └── HtmlReportRenderer.scala    # HTML-отчёт

src/test/scala/com/blindjudge/         # Тесты: ZIO Test + ScalaCheck
```

## Ограничения

- Анализируется только Scala (`.scala`, `.sc`), Java, Kotlin и Python не поддерживаются.
- Эвристики ошибаются в обе стороны: аккуратный код опытного разработчика может получить высокую оценку, а сгенерированный и вручную отредактированный код низкую.
- Правила настроены под студенческие работы курса по Scala + ZIO. На собственном коде BlindJudge даёт около 86% «ИИ», и это ожидаемо: проект намеренно использует cats (`StateT`, `WriterT`), которого нет в программе курса (M-3.1), а исходники правил содержат те самые строки, которые правила ищут (`example.com`, `placeholder`, M-0.4). Для работ, где cats входит в задание, M-3.1 отключается в `application.conf`: `"M-3.1" { enabled = false }`.
- Типы не учитываются: проект не компилируется, SemanticDB не используется.
- Анализ git-истории работает только при наличии папки `.git`.

## Лицензия

© 2026 Axiliyz. Все права защищены. Полный текст — в файле [LICENSE](LICENSE).

**Можно:** читать код, клонировать репозиторий, собирать, запускать и тестировать проект у себя для изучения или оценки навыков автора (например, при найме), а также менять локальную копию для этих целей.

**Нельзя без письменного разрешения автора:** использовать код полностью или частично в коммерческих продуктах, в продакшене или в своих проектах; распространять, публиковать и продавать код или его изменённые версии; выдавать код за свой.
