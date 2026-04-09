# BlindJudge — детектор AI-генерированного Scala-кода

Статический анализатор, определяющий вероятность того, что Scala-проект написан с помощью LLM (ChatGPT, Claude, Copilot и т.д.). Предназначен для преподавателей, проверяющих курсовые и лабораторные работы по Scala/ZIO.

## Что делает

BlindJudge анализирует Scala-репозиторий по **32 эвристическим правилам** на 5 уровнях детекции и выдаёт вероятность AI-генерации (0–100%) с пояснением и per-file breakdown.

**Пример вывода:**
```
AI score: 78%
Confidence: 72%
Explanation: Высокая вероятность AI-генерации. Ключевые маркеры: M-1.4 (95%), M-0.1 (90%), M-3.3 (85%).
Level scores: 1=0.65, 2=0.82, 3=0.71, 4=0.55, 5=0.40
```

## Требования

- **JDK 21+** (или GraalVM 21+)
- **SBT 1.9+**
- **Git** (для анализа git-истории и клонирования GitHub-репозиториев)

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
# Анализ локального проекта
sbt "run --local-path /path/to/scala-project"

# Анализ GitHub-репозитория
sbt "run --repo-url https://github.com/owner/repo"

# Короткая форма (bare URL)
sbt "run https://github.com/owner/repo"

# JSON-вывод
sbt "run --local-path /path/to/project --json"

# HTML-отчёт (откроется в браузере)
sbt "run --local-path /path/to/project --html"

# HTML-отчёт в конкретный файл
sbt "run --local-path /path/to/project --html report.html"
```

### Через fat JAR

```bash
java -jar target/scala-3.3.6/blindjudge.jar --local-path /path/to/project --html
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

32 правила сгруппированы в 5 уровней детекции. Каждый уровень вносит свою долю в итоговый скор:

| Уровень | Вес | Что детектирует | Примеры правил |
|---------|-----|-----------------|----------------|
| **Lexical** (0.10) | Паттерны в тексте/комментариях | Section delimiters (`// ====`), комментарий перед каждым методом, placeholder-значения, UPPER_CASE константы |
| **Syntactic** (0.25) | Конструкции языка | Scala 2 синтаксис в Scala 3 проекте (`implicit`, `extends App`), explicit `return`, `throw new`, `var`-аккумуляторы, `if (cond)` вместо `if cond` |
| **Structural** (0.35) | Архитектурные паттерны | Trait:Impl = 1:2 (Live + Test), companion object с ZLayer + given + factory, dead абстракции, unused sealed subtypes |
| **Semantic** (0.20) | Смысловые аномалии | `import cats` в ZIO-проекте, симметричные JSON-кодеки с неиспользуемым направлением, fork без supervision |
| **Statistical** (0.10) | Статистические метрики | Энтропия идентификаторов, сжатая git-история (4+ коммита за 1 час) |

### Почему эти правила

AI-модели (GPT-4, Claude, Copilot) при генерации Scala-кода демонстрируют характерные паттерны:

- **Scala 2 идиомы в Scala 3 проекте** — модели обучены преимущественно на Scala 2 корпусе и генерируют `implicit`, `sealed abstract class`, `extends App`
- **Избыточное документирование** — комментарий перед каждым методом, нарративные step-by-step объяснения
- **Шаблонная структура** — одинаковая длина методов, одинаковый размер файлов, Live + Test реализация для каждого trait
- **Java-измы** — `throw new`, `return`, `var`-аккумуляторы, `UPPER_CASE` константы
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
      lexical     = 0.10
      syntactic   = 0.25
      structural  = 0.35
      semantic    = 0.20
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

**Почему**: ZIO даёт типизированные ошибки (`IO[DetectionError, A]`), structured concurrency для параллельного анализа, и composable effects. Scala 3 — для opaque types, enums, extension methods.

**Альтернативы**:
- **cats-effect 3 + fs2** — более лёгкий, но нет typed error channel из коробки. Пришлось бы оборачивать в `EitherT` или использовать `MonadError`.
- **Kotlin + Arrow** — схожая функциональность, но Scala лучше подходит для анализа Scala-кода (scalameta — native Scala library).
- **Python + tree-sitter** — проще в разработке, но tree-sitter не имеет полноценного Scala-парсера с типами.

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

## Формат вывода

### Text (по умолчанию)

Компактный текстовый вывод: общий скор, confidence, explanation, level scores, top-10 маркеров с evidence, per-file breakdown.

### JSON (`--json`)

Полная структура `AIDetectionResult` в JSON. Удобно для интеграции с другими инструментами:

```json
{
  "overallScore": 0.78,
  "levelScores": { "1": 0.65, "2": 0.82, "3": 0.71, "4": 0.55, "5": 0.40 },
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

```
src/main/scala/com/blindjudge/
├── Boot.scala                          # Entry point, CLI, рендеринг
├── application/service/
│   ├── AIDetectionService.scala        # Оркестратор анализа
│   └── ScoreAggregator.scala           # Формулы скоринга
├── domain/
│   ├── error/DetectionError.scala      # Sealed hierarchy ошибок
│   ├── model/                          # Типы: Result, Marker, Level, URL, Snapshot
│   └── ports/AIDetectionPort.scala     # Контракт анализа
└── infrastructure/
    ├── ai_detection/
    │   ├── analysis/                   # ScalaMeta парсер, TreeTraversal
    │   ├── git/                        # Clone, snapshot, git metadata
    │   ├── rules/                      # 32 правила детекции
    │   └── JsonCodecs.scala            # zio-json encoders
    └── config/AppConfig.scala          # Загрузка HOCON конфигурации

src/test/scala/com/blindjudge/         # ~85 тестов (ZIO Test + ScalaCheck)
```

## Ограничения

- Анализ только Scala-кода (`.scala`, `.sc`). Не работает с Java, Kotlin, Python.
- Heuristic-based — возможны false positives (код опытного разработчика с "идеальным" стилем) и false negatives (AI-код, отредактированный вручную).
- Не анализирует семантику на уровне типов (нет компиляции/SemanticDB).
- Git-анализ работает только при наличии `.git` директории.
- HTML-отчёты загружают Tailwind CSS с CDN (нужен интернет).

## Лицензия

Курсовой проект. Используется в академических целях.
