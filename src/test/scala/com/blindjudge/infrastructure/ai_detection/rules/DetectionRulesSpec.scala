package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.GitMetadata
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.model.SourceFile
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.domain.config.AnalysisConfig
import com.blindjudge.domain.config.MetricsConfig
import com.blindjudge.domain.config.LevelWeightsConfig
import com.blindjudge.domain.config.RuleOverride
import java.nio.file.Path
import java.time.Instant
import zio.test.Assertion.*
import zio.test.ZIOSpecDefault
import zio.test.assert
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object DetectionRulesSpec extends ZIOSpecDefault:
  override def spec =
    suite("Detection rules")(
      suite("SectionDelimiterRule (M-0.1)")(
        test("detects section delimiters in comments") {
          for
            context <- buildContext(
              "Main.scala" ->
                """// ==================== Section ====================
                  |object Main
                  |// -------- subsection --------
                  |""".stripMargin
            )
            result <- SectionDelimiterRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-0.1")
        },
        test("does not trigger on regular comments") {
          for
            context <- buildContext(
              "Main.scala" ->
                """// This is a regular comment
                  |object Main
                  |// Another regular comment
                  |""".stripMargin
            )
            result <- SectionDelimiterRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("DisclaimerCommentRule (M-0.2)")(
        test("detects TODO/NOTE/WIP comments") {
          for
            context <- buildContext(
              "Service.scala" ->
                """object Service:
                  |  // TODO: implement real logic
                  |  // NOTE: this is a placeholder
                  |  // WIP
                  |  // should be replaced with production code
                  |  def run = ???
                  |""".stripMargin
            )
            result <- DisclaimerCommentRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-0.2")
        },
        test("does not trigger on code without disclaimer comments") {
          for
            context <- buildContext(
              "Pure.scala" ->
                """object Pure:
                  |  def add(a: Int, b: Int): Int = a + b
                  |""".stripMargin
            )
            result <- DisclaimerCommentRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("PlaceholderValueRule (M-0.4)")(
        test("detects example.com and placeholder URLs") {
          for
            context <- buildContext(
              "Config.scala" ->
                """object Config:
                  |  val apiUrl = "https://example.com/api"
                  |  val host = "localhost:8080"
                  |  val key = "your_api_key_here"
                  |""".stripMargin
            )
            result <- PlaceholderValueRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-0.4")
        },
        test("does not trigger on real URLs") {
          for
            context <- buildContext(
              "Config.scala" ->
                """object Config:
                  |  val apiUrl = "https://api.myservice.com/v1"
                  |""".stripMargin
            )
            result <- PlaceholderValueRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("TotalSuffixPatternRule (M-0.5)")(
        test("detects excessive AI-typical suffixes") {
          for
            context <- buildContext(
              "Domain.scala" ->
                """trait UserPort
                  |trait OrderPort
                  |class UserAdapter
                  |class OrderAdapter
                  |class UserReq
                  |class OrderResp
                  |class UserCmd
                  |class PaymentCmd
                  |""".stripMargin
            )
            result <- TotalSuffixPatternRule.evaluate(context)
          yield assertTrue(result.isDefined)
        },
        test("does not trigger when few names have suspicious suffixes") {
          for
            context <- buildContext(
              "Normal.scala" ->
                """object App:
                  |  val name = "hello"
                  |  def process(input: String): String = input.trim
                  |  val count = 42
                  |  def transform(x: Int): Int = x * 2
                  |  val config = Map.empty
                  |  def validate(s: String): Boolean = s.nonEmpty
                  |""".stripMargin
            )
            result <- TotalSuffixPatternRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("ExplicitLambdaRule (M-1.1)")(
        test("detects explicit lambdas that could use wildcard syntax") {
          for
            context <- buildContext(
              "Transforms.scala" ->
                """object Transforms:
                  |  val names = List("a", "b").map(x => x.toUpperCase)
                  |  val lengths = List("a", "b").map(s => s.length)
                  |  val trimmed = List(" a ", " b ").map(s => s.trim)
                  |  val heads = List(List(1), List(2)).map(l => l.head)
                  |  val reversed = List("a", "b").map(s => s.reverse)
                  |  val sizes = List(List(1), List(2)).map(l => l.size)
                  |""".stripMargin
            )
            result <- ExplicitLambdaRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-1.1")
        },
        test("does not trigger on proper wildcard usage") {
          for
            context <- buildContext(
              "Clean.scala" ->
                """object Clean:
                  |  val names = List("a", "b").map(_.toUpperCase)
                  |  val lengths = List("a", "b").map(_.length)
                  |""".stripMargin
            )
            result <- ExplicitLambdaRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("Scala2SyntaxRule (M-1.4)")(
        test("detects implicit keyword in Scala 3 code") {
          for
            context <- buildContext(
              "Main.scala" ->
                """object Main extends App:
                  |  implicit val x: Int = 1
                  |""".stripMargin
            )
            result <- Scala2SyntaxRule.evaluate(context)
          yield assert(result.map(_.definition.id))(isSome(equalTo("M-1.4")))
        },
        test("detects extends App pattern") {
          for
            context <- buildContext(
              "Main.scala" ->
                """object Main extends App:
                  |  println("hello")
                  |""".stripMargin
            )
            result <- Scala2SyntaxRule.evaluate(context)
          yield assertTrue(result.isDefined)
        },
        test("does not trigger on pure Scala 3 code") {
          for
            context <- buildContext(
              "Modern.scala" ->
                """@main def run(): Unit =
                  |  given x: Int = 1
                  |  println("hello")
                  |""".stripMargin
            )
            result <- Scala2SyntaxRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("ExcessiveTypeAnnotationsRule (M-1.6)")(
        test("detects excessive local type annotations") {
          for
            context <- buildContext(
              "Verbose.scala" ->
                """object Verbose:
                  |  val a: Int = 1
                  |  val b: String = "hello"
                  |  val c: Double = 3.14
                  |  val d: Boolean = true
                  |  val e: Long = 42L
                  |  val f: Char = 'x'
                  |""".stripMargin
            )
            result <- ExcessiveTypeAnnotationsRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-1.6")
        },
        test("does not trigger when type annotations are rare") {
          for
            context <- buildContext(
              "Inferred.scala" ->
                """object Inferred:
                  |  val a = 1
                  |  val b = "hello"
                  |  val c = 3.14
                  |  val d = true
                  |  val e = 42L
                  |  val f = 'x'
                  |""".stripMargin
            )
            result <- ExcessiveTypeAnnotationsRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("MethodLengthVarianceRule (M-1.5)")(
        test("detects low variance in method lengths") {
          for
            context <- buildContext(
              "Uniform.scala" ->
                """object Uniform:
                  |  def a(): Int =
                  |    val x = 1
                  |    x + 1
                  |
                  |  def b(): Int =
                  |    val x = 2
                  |    x + 2
                  |
                  |  def c(): Int =
                  |    val x = 3
                  |    x + 3
                  |
                  |  def d(): Int =
                  |    val x = 4
                  |    x + 4
                  |
                  |  def e(): Int =
                  |    val x = 5
                  |    x + 5
                  |""".stripMargin
            )
            result <- MethodLengthVarianceRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-1.5")
        },
        test("does not trigger when method lengths vary significantly") {
          for
            context <- buildContext(
              "Varied.scala" ->
                """object Varied:
                  |  def short(): Int = 1
                  |
                  |  def medium(): Int =
                  |    val a = 1
                  |    val b = 2
                  |    val c = 3
                  |    val d = 4
                  |    a + b + c + d
                  |
                  |  def long(): Int =
                  |    val a = 1
                  |    val b = 2
                  |    val c = 3
                  |    val d = 4
                  |    val e = 5
                  |    val f = 6
                  |    val g = 7
                  |    val h = 8
                  |    val i = 9
                  |    val j = 10
                  |    val k = 11
                  |    val l = 12
                  |    a + b + c + d + e + f + g + h + i + j + k + l
                  |
                  |  def tiny(): Int = 42
                  |""".stripMargin
            )
            result <- MethodLengthVarianceRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        },
        test("does not trigger when fewer than 4 methods") {
          for
            context <- buildContext(
              "Few.scala" ->
                """object Few:
                  |  def a(): Int = 1
                  |  def b(): Int = 2
                  |""".stripMargin
            )
            result <- MethodLengthVarianceRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("ForkWithoutSupervisionRule (M-3.3)")(
        test("detects naked fork") {
          for
            context <- buildContext(
              "Program.scala" ->
                """import zio.*
                  |
                  |object Program:
                  |  def run =
                  |    for
                  |      _ <- ZIO.succeed(1).fork
                  |    yield ()
                  |""".stripMargin
            )
            result <- ForkWithoutSupervisionRule.evaluate(context)
          yield assert(result.map(_.definition.id))(isSome(equalTo("M-3.3")))
        },
        test("stays silent when fork is joined") {
          for
            context <- buildContext(
              "Program.scala" ->
                """import zio.*
                  |
                  |object Program:
                  |  def run =
                  |    for
                  |      fiber <- ZIO.succeed(1).fork
                  |      _ <- fiber.join
                  |    yield ()
                  |""".stripMargin
            )
            result <- ForkWithoutSupervisionRule.evaluate(context)
          yield assert(result)(isNone)
        },
        test("stays silent when fork uses await") {
          for
            context <- buildContext(
              "Program.scala" ->
                """import zio.*
                  |
                  |object Program:
                  |  def run =
                  |    for
                  |      fiber <- ZIO.succeed(1).fork
                  |      _ <- fiber.await
                  |    yield ()
                  |""".stripMargin
            )
            result <- ForkWithoutSupervisionRule.evaluate(context)
          yield assert(result)(isNone)
        }
      ),
      suite("EnvConfigWithApplicationConfRule (M-3.4)")(
        test("detects sys.env.getOrElse when application.conf exists") {
          for
            context <- buildContextWithConf(
              hasConf = true,
              "Config.scala" ->
                """object Config:
                  |  val port = sys.env.getOrElse("PORT", "8080")
                  |  val host = System.getenv("HOST")
                  |""".stripMargin
            )
            result <- EnvConfigWithApplicationConfRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-3.4")
        },
        test("stays silent when no application.conf") {
          for
            context <- buildContextWithConf(
              hasConf = false,
              "Config.scala" ->
                """object Config:
                  |  val port = sys.env.getOrElse("PORT", "8080")
                  |""".stripMargin
            )
            result <- EnvConfigWithApplicationConfRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        },
        test("ignores env access in test files") {
          for
            context <- buildContextWithConf(
              hasConf = true,
              "src/test/scala/ConfigSpec.scala" ->
                """object ConfigSpec:
                  |  val port = sys.env.getOrElse("PORT", "8080")
                  |""".stripMargin
            )
            result <- EnvConfigWithApplicationConfRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("GitTemporalCoherenceRule (M-4.4)")(
        test("detects suspiciously compressed git history") {
          for
            context <- buildContextWithGit(
              commitCount = 5,
              firstCommitAt = Instant.parse("2024-01-01T10:00:00Z"),
              lastCommitAt = Instant.parse("2024-01-01T10:30:00Z"),
              distinctAuthors = 1
            )
            result <- GitTemporalCoherenceRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.probability >= 0.90)
        },
        test("detects moderately compressed history") {
          for
            context <- buildContextWithGit(
              commitCount = 3,
              firstCommitAt = Instant.parse("2024-01-01T00:00:00Z"),
              lastCommitAt = Instant.parse("2024-01-01T12:00:00Z"),
              distinctAuthors = 1
            )
            result <- GitTemporalCoherenceRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.probability >= 0.50)
        },
        test("stays silent for normal git history") {
          for
            context <- buildContextWithGit(
              commitCount = 50,
              firstCommitAt = Instant.parse("2024-01-01T00:00:00Z"),
              lastCommitAt = Instant.parse("2024-06-01T00:00:00Z"),
              distinctAuthors = 3
            )
            result <- GitTemporalCoherenceRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        },
        test("stays silent when no git metadata") {
          for
            context <- buildContext("A.scala" -> "object A")
            result <- GitTemporalCoherenceRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("IdentifierEntropyRule (M-4.3)")(
        test("stays silent when fewer than 40 subtokens") {
          for
            context <- buildContext(
              "Small.scala" ->
                """object Small:
                  |  val x = 1
                  |""".stripMargin
            )
            result <- IdentifierEntropyRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("FileSizeDispersionRule (M-2.5)")(
        test("detects low dispersion in file sizes") {
          val files = (1 to 6).map { i =>
            val content = (1 to 10).map(j => s"  val v$j = $j").mkString(s"object File$i:\n", "\n", "\n")
            s"File$i.scala" -> content
          }
          for
            context <- buildContext(files*)
            result <- FileSizeDispersionRule.evaluate(context)
          yield assertTrue(result.isDefined, result.get.definition.id == "M-2.5")
        },
        test("stays silent when file sizes vary a lot") {
          for
            context <- buildContext(
              "Tiny.scala" -> "object Tiny",
              "Small.scala" -> ("object Small:\n" + (1 to 10).map(i => s"  val v$i = $i\n").mkString),
              "Medium.scala" -> ("object Medium:\n" + (1 to 50).map(i => s"  val v$i = $i\n").mkString),
              "Large.scala" -> ("object Large:\n" + (1 to 150).map(i => s"  val v$i = $i\n").mkString)
            )
            result <- FileSizeDispersionRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        },
        test("stays silent when fewer than 4 files") {
          for
            context <- buildContext(
              "A.scala" -> "object A",
              "B.scala" -> "object B"
            )
            result <- FileSizeDispersionRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("BlockCommentWithCodeRule (M-2.6)")(
        test("detects a markdown fence inside a block comment") {
          for
            context <- buildContext("Task.scala" -> "/*\n * ```scala\n * def solve(): Int\n * ```\n */\nobject Task")
            result <- BlockCommentWithCodeRule.evaluate(context)
          yield assertTrue(result.isDefined)
        },
        test("stays silent when backticks are only inside a string literal") {
          for
            context <- buildContext("Rule.scala" -> "object Rule:\n  def isFence(line: String) = line.contains(\"```\")")
            result <- BlockCommentWithCodeRule.evaluate(context)
          yield assertTrue(result.isEmpty)
        }
      ),
      suite("MarkerRule helper")(
        test("triggered returns None for empty evidence") {
          val defn = MarkerDefinition("test", "test", DetectionLevel.Lexical, 1.0)
          val result = MarkerRule.triggered(defn, 0.8, Vector.empty)
          assertTrue(result.isEmpty)
        },
        test("triggered returns None for zero probability") {
          val defn = MarkerDefinition("test", "test", DetectionLevel.Lexical, 1.0)
          val result = MarkerRule.triggered(defn, 0.0, Vector("evidence"))
          assertTrue(result.isEmpty)
        },
        test("triggered returns Some for valid input") {
          val defn = MarkerDefinition("test", "test", DetectionLevel.Lexical, 1.0)
          val result = MarkerRule.triggered(defn, 0.8, Vector("evidence"))
          assertTrue(result.isDefined, result.get.probability == 0.8)
        },
        test("triggered clamps probability to [0, 1]") {
          val defn = MarkerDefinition("test", "test", DetectionLevel.Lexical, 1.0)
          val result = MarkerRule.triggered(defn, 2.5, Vector("evidence"))
          assertTrue(result.isDefined, result.get.probability == 1.0)
        },
        test("triggered returns None for negative probability") {
          val defn = MarkerDefinition("test", "test", DetectionLevel.Lexical, 1.0)
          val result = MarkerRule.triggered(defn, -0.5, Vector("evidence"))
          assertTrue(result.isEmpty)
        },
        test("clamp works correctly") {
          assertTrue(
            MarkerRule.clamp(-1.0) == 0.0,
            MarkerRule.clamp(0.0) == 0.0,
            MarkerRule.clamp(0.5) == 0.5,
            MarkerRule.clamp(1.0) == 1.0,
            MarkerRule.clamp(2.0) == 1.0
          )
        }
      ),
      suite("RuleCatalog")(
        test("contains all expected rules") {
          assertTrue(RuleCatalog.all.size == 32)
        },
        test("all rule IDs are unique") {
          val ids = RuleCatalog.all.map(_.definition.id)
          assertTrue(ids.distinct.size == ids.size)
        },
        test("all rule weights are positive") {
          assertTrue(RuleCatalog.all.forall(_.definition.weight > 0.0))
        },
        test("configured with default config returns all rules unchanged") {
          val rules = RuleCatalog.configured(MetricsConfig.default)
          assertTrue(rules.size == RuleCatalog.all.size)
        },
        test("configured filters out disabled rules") {
          val config = MetricsConfig(
            LevelWeightsConfig.default,
            Map("M-0.1" -> RuleOverride(enabled = false, weight = None))
          )
          val rules = RuleCatalog.configured(config)
          assertTrue(
            rules.size == RuleCatalog.all.size - 1,
            rules.forall(_.definition.id != "M-0.1")
          )
        },
        test("configured overrides rule weight") {
          val config = MetricsConfig(
            LevelWeightsConfig.default,
            Map("M-0.1" -> RuleOverride(enabled = true, weight = Some(0.10)))
          )
          val rules = RuleCatalog.configured(config)
          val overridden = rules.find(_.definition.id == "M-0.1").get
          assertTrue(overridden.definition.weight == 0.10)
        },
        test("configured preserves original weight when no override") {
          val config = MetricsConfig(
            LevelWeightsConfig.default,
            Map("M-0.2" -> RuleOverride(enabled = true, weight = None))
          )
          val rules = RuleCatalog.configured(config)
          val original = RuleCatalog.all.find(_.definition.id == "M-0.2").get
          val configured = rules.find(_.definition.id == "M-0.2").get
          assertTrue(configured.definition.weight == original.definition.weight)
        }
      )
    )

  private val analyzer = new ScalaMetaAnalyzer(AnalysisConfig(50, 1024 * 1024, 1))

  private def buildContext(files: (String, String)*) =
    val snapshot = RepositorySnapshot(
      root = Path.of("."),
      scalaFiles = files.toVector.map { case (path, content) =>
        SourceFile(path, content.linesIterator.toVector)
      },
      hasApplicationConf = false,
      gitMetadata = None
    )
    analyzer.buildContext(snapshot)

  private def buildContextWithConf(hasConf: Boolean, files: (String, String)*) =
    val snapshot = RepositorySnapshot(
      root = Path.of("."),
      scalaFiles = files.toVector.map { case (path, content) =>
        SourceFile(path, content.linesIterator.toVector)
      },
      hasApplicationConf = hasConf,
      gitMetadata = None
    )
    analyzer.buildContext(snapshot)

  private def buildContextWithGit(
    commitCount: Int,
    firstCommitAt: Instant,
    lastCommitAt: Instant,
    distinctAuthors: Int
  ) =
    val snapshot = RepositorySnapshot(
      root = Path.of("."),
      scalaFiles = Vector(SourceFile("A.scala", Vector("object A"))),
      hasApplicationConf = false,
      gitMetadata = Some(GitMetadata(commitCount, Some(firstCommitAt), Some(lastCommitAt), distinctAuthors))
    )
    analyzer.buildContext(snapshot)
