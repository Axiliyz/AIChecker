package com.blindjudge.domain.model

final case class SourceFile(
    relativePath: String,
    lines: Vector[String]
)
