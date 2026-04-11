package com.blindjudge.domain.model

enum DetectionLevel(val index: Int):
  case Lexical     extends DetectionLevel(1)
  case Syntactic   extends DetectionLevel(2)
  case Structural  extends DetectionLevel(3)
  case Semantic    extends DetectionLevel(4)
  case Statistical extends DetectionLevel(5)
