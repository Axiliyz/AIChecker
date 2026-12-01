package com.blindjudge.infrastructure.ai_detection.analysis

import com.blindjudge.domain.model.SourceFile
import scala.meta.Source

final case class ParsedScalaFile(
    file: SourceFile,
    tree: Option[Source],
    parseError: Option[String],
    identifiers: Vector[String],
    commentLines: Vector[(Int, String)]
)
