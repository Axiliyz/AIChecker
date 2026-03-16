# AI-маркеры в коде: полное исследование (Scala-фокус)

> Дата: 2026-03-04
> Контекст: исследование паттернов AI-генерации кода, детектируемость, Scala-специфика

---

## Уровень 0: Лексический (regex/tokenizer)

### M-0.1 Секционные разделители ★★★★★
```
// ====== Section ======
// ============ Header ============
// --- subsection ---
```
- **Почему:** AI структурирует файл как документ для собственной навигации
- **Детект:** `^\s*//\s*[=\-]{3,}.*[=\-]{3,}\s*$`
- **FP:** ~0% в production Scala-коде
- **Robustness:** Средняя (легко удалить вручную)

---

### M-0.2 Disclaimer-комментарии ★★★★
```scala
// Note: В реальном приложении нужно подключить все слои
// TODO: в production загружать из application.conf
// WIP — требует доработки
```
- **Почему:** AI не реализовал фичу, но "честно" предупреждает
- **Детект:** `(Note:|TODO:|WIP|В реальном|В production|в будущем|needs to be|should be replaced)`
- **FP:** Средний (люди тоже пишут TODO, но без объяснительного контекста)
- **Robustness:** Низкая (легко удалить)

---

### M-0.3 Тавтологические комментарии ★★★★
```scala
// Получаем студента по ID
val student = studentRepo.findById(id)
// Сохраняем результат
_ <- repo.save(result)
```
- **Почему:** AI комментирует ЧТО делает код; человек — ПОЧЕМУ
- **Детект:** NLP similarity(comment, next_line) > 0.7 (лемматизация + cosine)
- **FP:** Низкий при высоком пороге
- **Robustness:** Средняя

---

### M-0.4 Placeholder-значения ★★★
```scala
sys.env.getOrElse("BOT_URL", "https://example.com/privacy-policy")
val apiUrl = "https://api.example.com/v1"
```
- **Почему:** AI использует RFC 2606 резервные домены как defaults
- **Детект:** `(example\.com|example\.org|localhost:8080|YOUR_.*_HERE|PLACEHOLDER)`
- **FP:** Средний
- **Robustness:** Низкая

---

### M-0.5 Суффиксные паттерны — тотальное применение ★★★
```scala
studentOpt, submissionOpt, workOpt   // Opt суффикс у ВСЕХ Option
offsetRef, statesRef                  // Ref суффикс у ВСЕХ ZIO Ref
CheckOrchestratorLive, StudentServiceLive  // Live у ВСЕХ реализаций
```
- **Детект:** Если >60% Option-переменных имеют `Opt` суффикс → AI
- **Суффиксы-маркеры:** `Opt`, `Str`, `Ref`, `Live`, `Cmd`, `Req`, `Resp`, `Port`, `Adapter`
- **FP:** Средний (суффиксы правильные, но тотальность — маркер)
- **Robustness:** Средняя

---

## Уровень 1: Синтаксический (Scalameta AST)

### M-1.1 Явные лямбды вместо wildcard ★★★★
```scala
// AI:
list.map(element => element.value)
list.filter(student => student.isActive)

// Human:
list.map(_.value)
list.filter(_.isActive)
```
- **Детект Scalameta:**
```scala
tree.collect {
  case Term.Function(List(param), body: Term.Select)
    if body.qual.toString == param.name.value => "explicit_lambda"
}
// AI: explicit / total > 0.4
// Human: explicit / total < 0.15
```
- **FP:** Низкий (в Scala _ идиоматичен)
- **Robustness:** Высокая

---

### M-1.2 Комментарий на каждый шаг for-comprehension ★★★★★
```scala
for
  // Обновляем статус на InProgress
  _ <- submissionRepo.update(...)
  // Получаем локальную копию репозитория
  repoHandle <- gitPort.obtainRepository(...)
  // Выполняем все проверки последовательно
  results <- ZIO.foreach(...)
yield results
```
- **Почему:** AI генерирует for как список шагов алгоритма
- **Детект:** В AST найти `Term.ForYield`, проверить долю enumerator'ов с предшествующим comment node
- **FP:** ~0% — уникальный AI-паттерн
- **Robustness:** Средняя

---

### M-1.3 Exhaustive match везде ★★
```scala
// AI всегда генерирует все кейсы sealed trait:
status match
  case Pending    => "⏳"
  case InProgress => "🔄"
  case Completed  => "✅"
  case Failed     => "❌"
// Human: case _ => или Map(...)
```
- **Детект:** `Term.Match` с N case clauses == количество sealed subclasses
- **FP:** Высокий (exhaustive match — правильно, но AI делает тотально)
- **Robustness:** Высокая

---

### M-1.4 Scala 2 синтаксис в Scala 3 проекте (маркер GPT-4) ★★★★
```scala
// GPT-4 пишет в Scala 3 проекте:
implicit val encoder: JsonEncoder[Foo] = ...
case class Foo(...) extends Product with Serializable
object MyApp extends App { ... }
sealed abstract class Status

// Scala 3 правильно:
given JsonEncoder[Foo] = ...
case class Foo(...)
@main def myApp(): Unit = ...
enum Status { case ... }
```
- **Детект:**
```scala
Mod.Implicit()              // должно быть Mod.Given()
Init(Type.Name("App"), ...) // должно быть @main
Type.With(...)              // extends A with B — Scala 2 паттерн
```
- **FP:** Минимальный
- **Robustness:** Высокая (структурный признак)

---

### M-1.5 CV длин методов < 0.6 ★★★
```
AI:    ████████████ (методы 8-20 строк, низкая дисперсия)
Human: Бимодальное: много 1-3 строк + редкие 50+
```
- **Детект Scalameta:**
```scala
val lengths = tree.collect { case d: Defn.Def => d.pos.endLine - d.pos.startLine }
val mean = lengths.sum.toDouble / lengths.size
val cv = math.sqrt(lengths.map(l => math.pow(l - mean, 2)).sum / lengths.size) / mean
// AI: cv < 0.6 | Human: cv > 1.2
```
- **FP:** Средний
- **Robustness:** Высокая

---

### M-1.6 Лишние type annotations ★★
```scala
// AI: явные аннотации даже там где inference работает
val studentOpt: Option[Student] = studentRepo.findById(id)
val results: List[CheckResult] = List.empty[CheckResult]

// Human: аннотации только на def и неочевидных местах
val studentOpt = studentRepo.findById(id)
```
- **Детект:** annotated_vals / total_vals > 0.5 → AI (Human: < 0.2)
- **FP:** Высокий в строгих codebases
- **Robustness:** Высокая

---

### M-1.7 Perfect import organization ★★
```scala
// AI: сгруппированы, алфавитный порядок, без wildcard
import zio.*
import zio.logging.backend.SLF4J

import com.blindjudge.application.*
import com.blindjudge.domain.model.*
```
- **Детект:** 0 unused imports (`scalac -Wunused:imports`), пустые строки между группами
- **FP:** Высокий (scalafmt + Organize Imports нивелирует)
- **Robustness:** Низкая

---

## Уровень 2: Структурный (AST + граф зависимостей)

### M-2.1 Соотношение trait : implementation ≈ 1:2 ★★★★
```scala
// AI: каждый trait → *Live + *InMemory (или мок)
trait StudentRepository → PostgresStudentRepository + InMemoryStudentRepository
trait CheckSystemPort   → CheckSystemAdapter + (мок)
```
- **Детект:** impl_count / trait_count ≈ 2.0 (AI) vs неравномерно (Human)
- **FP:** Низкий
- **Robustness:** Высокая

---

### M-2.2 Companion object "completeness score" ★★★★
```scala
// AI создаёт полный набор в companion:
object MyService:
  def doThing(...) = ZIO.serviceWithZIO(_.doThing(...))  // 1. Accessors
  val live: ZLayer[...] = ZLayer.fromFunction(...)        // 2. ZLayer
  given JsonDecoder[MyService] = ...                      // 3. Givens
```
- **Детект:** `hasAccessors && hasLayer && hasGivens` → сильный AI сигнал
- **FP:** Низкий при всех трёх флагах
- **Robustness:** Высокая

---

### M-2.3 Мёртвые абстракции ★★★★
```scala
// Trait определён, одна реализация, в остальном коде используется конкретный тип
trait CourseLoader { def loadAllCourses: Task[List[CourseDefinition]] }
// Везде используется JsonCourseLoaderLive напрямую
```
- **Детект:** trait usage_count == 1 (только в ZLayer.fromFunction) → мёртвая абстракция
- **FP:** Низкий
- **Robustness:** Высокая

---

### M-2.4 Unused sealed subtypes ★★★★
```scala
// AI определяет все мыслимые ошибки сразу, используются не все
case class RepositoryAccessDenied(uri: String) extends GitError  // используется?
case class AuthenticationError(uri: String) extends GitError     // используется?
```
- **Детект:** unusedSubtypes / totalSubtypes > 0.3 → AI
- **FP:** Низкий
- **Robustness:** Высокая

---

### M-2.5 Дисперсия размеров файлов ★★
```
AI-проект:    все файлы ~100-200 строк (равномерно)
Human-проект: Boot.scala=500, Utils.scala=20, Core.scala=800
```
- **Детект:** `cv = stdev(sizes) / mean(sizes)` — AI: cv < 0.5, Human: cv > 1.0
- **FP:** Средний
- **Robustness:** Высокая

---

## Уровень 3: Семантический

### M-3.1 Валидация невозможных состояний ★★★
```scala
// AI добавляет проверку того, что тип системы уже гарантирует:
// name уже валиден на предыдущем шаге, но AI проверяет снова
if name.isEmpty then ZIO.fail("Имя не может быть пустым")
```
- **Детект:** Статический flow analysis — проверка условий после уже гарантирующих guard'ов
- **FP:** Средний
- **Robustness:** Высокая

---

### M-3.2 Симметричные пары без использования одной стороны ★★★
```scala
// AI создаёт оба, но Student не сериализуется в JSON в проекте
given JsonDecoder[Student] = DeriveJsonDecoder.gen[Student]
given JsonEncoder[Student] = DeriveJsonEncoder.gen[Student]  // лишний
```
- **Детект:** `(encoders.keySet intersect decoders.keySet).filter(isUsedOnlyOneWay)`
- **FP:** Средний
- **Robustness:** Высокая

---

### M-3.3 Fork без supervision ★★★★
```scala
// AI (и потенциальный баг):
_ <- checkOrchestrator.runChecks(...).fork
// Файбер запущен и забыт — ошибки проглатываются

// Правильно:
fiber <- checkOrchestrator.runChecks(...).fork
_     <- fiber.join.catchAll(err => ZIO.logError(s"Check failed: $err"))
```
- **Детект:** `Term.Select(_, Term.Name("fork"))` без последующего `.join`/`.await` в том же for
- **FP:** Низкий (это и AI-маркер, и реальный баг)
- **Robustness:** Высокая

---

### M-3.4 Config из env при наличии application.conf ★★★
```scala
// AI игнорирует существующий application.conf и читает из env:
sys.env.getOrElse("BOT_PRIVACY_URL", "https://example.com/privacy-policy")
// При этом в проекте есть ConfigFactory
```
- **Детект:** `sys.env.getOrElse` в нетестовом коде при наличии `application.conf`
- **FP:** Средний
- **Robustness:** Средняя

---

## Уровень 4: Статистический (ML-подход)

### M-4.1 Перплексия под code LM ★★★★
- Обучить small LM на human Scala (GitHub корпус), вычислить perplexity
- AI-код: perplexity 15–40 (слишком предсказуем)
- Human-код: perplexity 60–150
- **Риск:** circular reasoning, требует обученной модели

---

### M-4.2 AST subtree KL-divergence ★★★★
```python
# Извлечь все поддеревья до глубины 5
# Сравнить частоты с reference human Scala corpus
kl_div = sum(p * log(p/q) for p, q in zip(ai_freq, human_ref))
# AI: kl_div < 0.3 | Human: kl_div > 0.8
```
- **Инструменты:** Scalameta + scikit-learn

---

### M-4.3 Энтропия идентификаторов ★★★
```python
# Разбить camelCase → токены, вычислить Shannon entropy
# AI: выше энтропия (больше словарных токенов)
# Human: доменная специфика снижает энтропию
```

---

### M-4.4 Git temporal coherence ★★★★★
```bash
git log --oneline src/main/scala/ | wc -l
# AI: 1-3 коммита на файл, giant commit с идеальным кодом
# Human: 15-50 коммитов, постепенная эволюция стиля
```
- **Сигнал:** Очень высокий
- **Robustness:** Минимальная (легко сделать много коммитов)

---

## Дифференциация между моделями

| Маркер | Claude | GPT-4 | Gemini | Copilot |
|--------|--------|-------|--------|---------|
| Scala 2 `implicit` в Scala 3 | Редко | Часто | Часто | Контекстно |
| `private[package]` visibility | Последовательно | Непоследовательно | Непоследовательно | Зеркалит контекст |
| Секционные разделители `// ====` | Да | Да | Редко | Нет |
| Markdown в комментариях (`**bold**`) | Нет | Да | Иногда | Нет |
| `extends Product with Serializable` | Нет | Да | Да | Нет |
| `object X extends App` вместо `@main` | Нет | Да | Да | Контекстно |
| Смешение стилей в одном файле | Редко | Редко | Часто | Нет |
| Галлюцинация API методов | Редко | Иногда | Иногда | Часто |
| `.jittered` вместо `.jitter` (ZIO) | Нет | Да | Да | Да |
| Docstring на каждый private метод | Иногда | Часто | Иногда | Нет |
| `// Here is the implementation` | Нет | Часто | Иногда | Нет |

---

## Сводная матрица

| ID | Маркер | Уровень | Инструмент | Сигнал | FP риск | Robustness |
|----|--------|---------|-----------|--------|---------|------------|
| M-0.1 | Секционные разделители | Lexical | regex | ★★★★★ | Мин | Средняя |
| M-0.2 | Disclaimer-комментарии | Lexical | regex | ★★★★ | Средний | Низкая |
| M-0.3 | Тавтологические комментарии | Lexical | NLP | ★★★★ | Низкий | Средняя |
| M-0.4 | Placeholder-значения | Lexical | regex | ★★★ | Средний | Низкая |
| M-0.5 | Суффиксные паттерны тотально | Lexical | tokenizer | ★★★ | Средний | Средняя |
| M-1.1 | Явные лямбды вместо `_` | AST | Scalameta | ★★★★ | Низкий | Высокая |
| M-1.2 | Комментарий на шаг for | AST | Scalameta | ★★★★★ | Мин | Средняя |
| M-1.3 | Exhaustive match везде | AST | Scalameta | ★★ | Высокий | Высокая |
| M-1.4 | Scala 2 синтаксис в Scala 3 | AST | Scalameta | ★★★★ | Мин | Высокая |
| M-1.5 | CV длин методов < 0.6 | AST | Scalameta | ★★★ | Средний | Высокая |
| M-1.6 | Лишние type annotations | AST | Scalameta | ★★ | Высокий | Высокая |
| M-1.7 | Perfect import organization | Lexical | regex | ★★ | Высокий | Низкая |
| M-2.1 | trait:impl ratio ≈ 1:2 | Structural | граф | ★★★★ | Низкий | Высокая |
| M-2.2 | Companion completeness score | Structural | Scalameta | ★★★★ | Низкий | Высокая |
| M-2.3 | Мёртвые абстракции | Structural | call graph | ★★★★ | Низкий | Высокая |
| M-2.4 | Unused sealed subtypes | Structural | Scalameta | ★★★★ | Низкий | Высокая |
| M-2.5 | Дисперсия размеров файлов | Structural | fs | ★★ | Средний | Высокая |
| M-3.1 | Валидация невозможных состояний | Semantic | flow | ★★★ | Средний | Высокая |
| M-3.2 | Симметричные пары без использования | Semantic | call graph | ★★★ | Средний | Высокая |
| M-3.3 | Fork без supervision | Semantic | Scalameta | ★★★★ | Низкий | Высокая |
| M-3.4 | Config из env при наличии conf | Semantic | fs | ★★★ | Средний | Средняя |
| M-4.1 | Перплексия под LM | Statistical | LM | ★★★★ | Средний | Высокая |
| M-4.2 | AST subtree KL-divergence | Statistical | AST+ML | ★★★★ | Низкий | Высокая |
| M-4.3 | Энтропия идентификаторов | Statistical | NLP | ★★★ | Средний | Высокая |
| M-4.4 | Git temporal coherence | VCS | git | ★★★★★ | Низкий | Мин |

---

## Composite detector

```scala
case class AIScore(
  lexical: Double,     // M-0.x
  syntactic: Double,   // M-1.x
  structural: Double,  // M-2.x
  semantic: Double,    // M-3.x
  statistical: Double  // M-4.x
):
  def composite: Double =
    lexical    * 0.10 +  // легко правится — низкий вес
    syntactic  * 0.25 +
    structural * 0.35 +  // самый надёжный
    semantic   * 0.20 +
    statistical * 0.10

// Пороги:
// composite > 0.7 → высокая вероятность AI
// composite 0.4–0.7 → неопределённо
// composite < 0.4 → скорее human
```

**Лучшие одиночные маркеры** (без ML): M-0.1 + M-1.2 + M-4.4 → ~85% точность

---

## Критика таблицы GPT (для сравнения)

- Колонка "Robustness" противоречива: "Высокая (легко удалить)" — оксюморон
- Форматирование-раздел бесполезен в проектах с scalafmt/prettier (~85% проектов)
- Нет Scala-специфики вообще
- Риски FP занижены для "учебных" комментариев (FP высок для студентов-джунов)
- Пропущены: дисперсия методов, мёртвые абстракции, fork без supervision, temporal coherence
