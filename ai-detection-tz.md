# ТЗ: Система детекции AI-генерированного кода в BlindJudge

## 1. Проблема и контекст

В проекте **BlindJudge** возникает задача автоматического выявления, был ли код студента написан человеком или сгенерирован нейросетью (Claude, GPT-4, Gemini, Copilot). Это критично для:

- **Честности оценивания** — студент должен писать код сам, а не полагаться на AI
- **Обучающего эффекта** — выявление помогает направить студента на самостоятельную работу
- **Статистики** — анализ, насколько распространена помощь AI среди студентов

Текущий подход: ручная проверка преподавателем. **Нужна автоматизация.**

---

## 2. Цель и успех

### Основная цель
Разработать **универсальный детектор AI-кода для Scala**, встраиваемый в pipeline BlindJudge. Детектор должен:

1. Анализировать исходный код студента
2. Вычислять **score вероятности AI-генерации** (0...1)
3. Различать между разными AI-моделями (Claude, GPT-4, Gemini, Copilot)
4. Минимизировать false positives (не обвинять человека в AI)

### Критерии успеха
- ✅ Скорость анализа: **< 500ms** на файл (интегрируется в CheckOrchestrator)
- ✅ Точность: **≥ 85%** на тестовом наборе (смешанные human/AI варианты)
- ✅ Поддержка Scala 3.3.6 синтаксиса и ZIO паттернов
- ✅ Документирован с примерами для преподавателей
- ✅ Масштабируемо: готово для 100+ студентов в семестр

---

## 3. Функциональные требования

### 3.1 Входные данные
- **Исходный код**: .scala файлы из клонированного репозитория студента
- **Метаданные**: git log (даты коммитов, авторство, message patterns)
- **Опционально**: история редактирования файла (если доступна)

### 3.2 Анализ: пять измерений

#### Level 1: Лексические маркеры (10% веса)
- Паттерны именования переменных и функций
- Комментарии (содержание, стиль, языковые ошибки)
- Использование неестественно популярных слов ("obviously", "indeed", "utilize")
- Отсутствие типичных для человека опечаток и хаоса в истории

#### Level 2: Синтаксические маркеры (25% веса)
- Scala 2 синтаксис в Scala 3 проекте (признак свежего генерированного кода)
- Избыточные импорты, неиспользуемые переменные с `_` префиксом
- Излишние скобки в match/for (Scalafmt переписывает, но AI-код часто не отформатирован)
- Inconsistency в стиле (смешивание `val`/`lazy val`, разные подходы в одном файле)

#### Level 3: Структурные маркеры (35% веса) — **ОСНОВНОЙ СИГНАЛ**
- ZIO паттерны: неправильный `fork` без supervision, нарушение accessor pattern
- Отсутствие onion architecture (импорты зависят неправильно)
- `private[blindjudge]` visibility на implementation классах (AI часто пропускает)
- Copy-paste логика (одинаковые методы, незначительные вариации)
- Странные обработки ошибок: игнорирование `DomainError`, generic `Exception` catches

#### Level 4: Семантические маркеры (20% веса)
- Нарушение domain-driven дизайна (логика в неправильном слое)
- Неполная обработка ошибок: happy path ✓, но edge cases пропущены
- Отсутствие явного контекста (код выглядит как standalone, но зависит от глобального состояния)
- Невысокая переиспользуемость: функции написаны для одного узкого случая

#### Level 5: Статистические маркеры (10% веса)
- **Git temporal coherence**: коммиты в один день, все сразу, без итераций = high AI signal
- Перплексия (entropy) токен-последовательностей (очень низкая = AI, очень высокая = опечатки)
- Распределение строк кода по функциям (AI любит均匀 распределение, люди — асимметричное)

### 3.3 Выход (Output)

```scala
case class AIDetectionResult(
  overallScore: Double,        // 0.0 - 1.0, >0.7 = high AI probability
  levelScores: Map[Int, Double], // 1-5, each 0.0-1.0
  mostLikelyModel: Option[String], // "Claude", "GPT-4", "Gemini", "Copilot", null
  markers: List[DetectedMarker], // list of triggered markers + evidence
  confidence: Double,           // 0.6-1.0, how sure are we
  explanation: String           // human-readable summary for teacher
)

case class DetectedMarker(
  id: String,                   // e.g. "M-3.2"
  name: String,
  level: Int,
  evidence: String,             // e.g. "file.scala:42: found 'val x: _ = ...'",
  weight: Double,
  aiProbability: Double         // 0.0-1.0 how much this marker indicates AI
)
```

### 3.4 Интеграция в BlindJudge

- **Новая проверка**: `AIDetectionCheck` в `domain/dsl/CheckConfig.scala`
- **Новый результат**: `AIDetectionCheckResult` extends `CheckResult`
- **Обновить CheckOrchestrator**: запустить AI-детектор после базовых проверок
- **UI в Telegram**: показывать результат как "AI-вероятность: 78% (GPT-4)"

---

## 4. Нефункциональные требования

| Требование | Значение |
|---|---|
| **Язык** | Scala 3.3.6 |
| **Фреймворк** | ZIO 2.0.8 (async port `AIDetectionPort`) |
| **Производительность** | < 500ms на .scala файл |
| **Точность** | ≥ 85% на тестовом наборе |
| **Масштабируемость** | параллельный анализ файлов |
| **Тестовое покрытие** | unit-тесты для каждого маркера, интеграционные тесты |
| **Документация** | примеры для преподавателя, как интерпретировать результаты |

---

## 5. Архитектура решения

### 5.1 Layered design

```
domain/
  ports/
    AIDetectionPort.scala          ← trait, ZIO accessor
  dsl/
    CheckConfig.scala              ← добавить AIDetectionCheck

infrastructure/
  ai_detection/
    AIDetectionSystemAdapter.scala ← impl AIDetectionPort
    markers/
      LexicalMarkerDetector.scala
      SyntacticMarkerDetector.scala
      StructuralMarkerDetector.scala
      SemanticMarkerDetector.scala
      StatisticalMarkerDetector.scala
    analysis/
      ScalaASTAnalyzer.scala        ← Scalameta
      GitAnalyzer.scala             ← git temporal coherence
      TokenPerplexityAnalyzer.scala  ← entropy scoring

application/
  services/
    AIDetectionService.scala        ← orchestrator, weighted scoring
```

### 5.2 Dependencies

- **scalameta**: AST parsing Scala 3 кода
- **git4s** (or JGit wrapper): анализ истории коммитов
- **circe**: JSON/YAML с конфигом для весов маркеров

---

## 6. Этапы разработки

### Фаза 1: Foundation (неделя 1-2)
- [ ] Добавить `AIDetectionPort` trait в domain
- [ ] Создать структуру детекторов
- [ ] Реализовать lexical & syntactic маркеры (15 из 25)
- [ ] Прототип scoring formula
- [ ] Unit-тесты для каждого маркера

### Фаза 2: Core (неделя 3-4)
- [ ] Structural маркеры (ZIO patterns, onion violations)
- [ ] Semantic маркеры (domain violations)
- [ ] Git temporal coherence analyzer
- [ ] Дифференциация моделей (Claude vs GPT-4 vs Gemini)

### Фаза 3: Optimization & Integration (неделя 5)
- [ ] Token perplexity analyzer
- [ ] Performance tuning (< 500ms)
- [ ] Интеграция в CheckOrchestrator
- [ ] Telegram UI для результатов

### Фаза 4: QA & Documentation (неделя 6)
- [ ] Тестовый набор: 50 human samples + 50 AI samples
- [ ] Тестирование point accuracy
- [ ] Документация для преподавателей
- [ ] Deployment & monitoring

---

## 7. Примеры использования (для преподавателя)

### Пример 1: Human code (low AI score)
```
Студент: Иван П.
Файл: Main.scala
AI-Score: 0.28 (likely human)

Маркеры:
- Опечатка в комментарии (M-1.1): "// dont ferget to handle errors"
- Асимметричное распределение LOC (M-5.1): main=150, helpers=20,40,15
- Несовместимые имена: camelCase + snake_case (M-1.2)
- Git: 7 коммитов за 3 дня, разные месяцы (M-5.2)

Вывод: Код выглядит как работа человека. Рекомендация: принять.
```

### Пример 2: AI code (high score)
```
Студент: Петр Т.
Файл: Main.scala
AI-Score: 0.82 (likely AI, model: GPT-4)

Маркеры:
- Scala 2 syntax в Scala 3 проекте (M-2.3): 3 instances
- ZIO fork без supervision (M-3.3): line 87
- Нарушение accessor pattern (M-3.1): RepositoryPort.clone called directly
- Идеальное распределение LOC (M-5.1): все функции 30-40 строк
- Git: все коммиты в один день, вечер (M-5.2)

Вывод: Высокая вероятность AI-генерации. Рекомендация: обсудить со студентом.
```

---

## 8. Success metrics & KPIs

- **Precision**: ≥ 92% (не обвинять человека в AI)
- **Recall**: ≥ 78% (поймать реальный AI-код)
- **False Positive Rate**: < 8% (важно для справедливости)
- **Response Time**: p95 < 500ms
- **Model Differentiation Accuracy**: ≥ 70% (отличить GPT-4 от Claude)

---

## 9. Риски и mitigation

| Риск | Вероятность | Impact | Mitigation |
|---|---|---|---|
| False positives → студент обвинит в несправедливости | Высокая | Высокий | Делать confidence ≥ 0.85, всегда давать подробное объяснение |
| AI-модели эволюционируют → маркеры устаревают | Средняя | Средний | Версионировать маркеры, создать feedback loop для преподавателей |
| Scala 3.3.6 специфика → не работает на других версиях | Низкая | Средний | Документировать поддерживаемые версии |
| Performance: анализ 100 файлов = 50 сек | Средняя | Средний | Параллелизм, кеширование AST, отключение heavy анализов для больших файлов |

---

## 10. Deliverables

1. ✅ **Исходный код**: `src/main/scala/com/blindjudge/infrastructure/ai_detection/`
2. ✅ **Тесты**: `src/test/scala/com/blindjudge/infrastructure/ai_detection/`
3. ✅ **Документация**:
   - `docs/ai-detection-guide.md` (для преподавателей)
   - `docs/ai-detection-architecture.md` (для разработчиков)
4. ✅ **Пример конфигурации**: `application.conf` + weights для маркеров
5. ✅ **Telegram UI**: обновленные сообщения с AI-score

---

## 11. Успешно завершено когда...

- ✅ Скомпилировалось, тесты проходят
- ✅ Интегрировано в CheckOrchestrator, работает в реальном submission потоке
- ✅ Протестировано на 50+ примерах (human & AI)
- ✅ Преподавателю понятно, как интерпретировать результаты
- ✅ Точность ≥ 85%, false positive < 8%

---

**Автор**: AI Detection Research Team
**Версия**: 1.0
**Дата**: 2026-03-16
**Статус**: Ready for Development
