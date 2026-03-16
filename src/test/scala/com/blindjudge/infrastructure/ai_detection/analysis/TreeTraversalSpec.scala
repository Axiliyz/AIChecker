package com.blindjudge.infrastructure.ai_detection.analysis

import scala.meta.*
import scala.meta.dialects
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object TreeTraversalSpec extends ZIOSpecDefault:
  override def spec =
    suite("TreeTraversal")(
      test("collects all identifiers from simple code") {
        val source = parseScala(
          """object Foo:
            |  val bar = 1
            |  def baz(x: Int): Int = x + 1
            |""".stripMargin
        )
        val names = TreeTraversal.collect(source) { case name: Name => name.value }
        assertTrue(
          names.contains("Foo"),
          names.contains("bar"),
          names.contains("baz"),
          names.contains("x")
        )
      },
      test("returns empty vector for empty partial function") {
        val source = parseScala("object A")
        val result = TreeTraversal.collect(source) { case _: scala.meta.Defn.Trait => "found" }
        assertTrue(result.isEmpty)
      },
      test("collects nested definitions") {
        val source = parseScala(
          """object Outer:
            |  object Inner:
            |    val deep = 42
            |""".stripMargin
        )
        val objects = TreeTraversal.collect(source) { case obj: scala.meta.Defn.Object => obj.name.value }
        assertTrue(objects.contains("Outer"), objects.contains("Inner"))
      },
      test("collects method definitions") {
        val source = parseScala(
          """class Calc:
            |  def add(a: Int, b: Int): Int = a + b
            |  def sub(a: Int, b: Int): Int = a - b
            |""".stripMargin
        )
        val methods = TreeTraversal.collect(source) { case defn: scala.meta.Defn.Def => defn.name.value }
        assertTrue(methods.contains("add"), methods.contains("sub"), methods.size == 2)
      }
    )

  private def parseScala(code: String): Source =
    dialects.Scala3(code).parse[Source] match
      case scala.meta.parsers.Parsed.Success(tree) => tree
      case error => throw new RuntimeException(s"Parse failed: $error")
