package com.blindjudge.infrastructure.ai_detection.analysis

import scala.meta.Tree

object TreeTraversal:
  def collect[A](tree: Tree)(pf: PartialFunction[Tree, A]): Vector[A] =
    val builder = Vector.newBuilder[A]

    def loop(current: Tree): Unit =
      if pf.isDefinedAt(current) then builder += pf(current)
      current.children.foreach(loop)

    loop(tree)
    builder.result()
