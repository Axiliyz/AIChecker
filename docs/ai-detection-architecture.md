# AI Detection Architecture

## Слои

- `domain`: модели результата, ошибок и входных источников.
- `application`: orchestration и aggregation score.
- `infrastructure`: загрузка репозитория, чтение git-метаданных, парсинг Scala и правила детекции.
- `Boot.scala`: CLI entrypoint.

## Поток обработки

1. Валидируем источник репозитория.
2. Для GitHub URL клонируем или обновляем кэшированную локальную копию.
3. Строим `RepositorySnapshot` с безопасными ограничениями по числу и размеру файлов.
4. Парсим Scala 3 код через Scalameta.
5. Запускаем набор `MarkerRule`.
6. Агрегируем level scores, общий score, confidence и наиболее вероятную модель.

## Реализованные маркеры

- lexical: секционные комментарии, disclaimer/TODO, placeholder-значения, тотальные суффиксы;
- syntactic: explicit lambda, Scala 2 syntax в Scala 3, избыток local type annotations, low method length variance;
- structural/semantic/statistical: fork без supervision, env config при `application.conf`, git temporal coherence, identifier entropy, dispersion file sizes.
