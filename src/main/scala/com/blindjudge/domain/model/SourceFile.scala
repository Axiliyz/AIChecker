package com.blindjudge.domain.model

final case class SourceFile(
  relativePath: String,
  content: String,
  lines: Vector[String]
)
