package com.blindjudge.domain.model

enum DetectionLevel(val index: Int, val weight: Double):
  case Lexical extends DetectionLevel(1, 0.10)
  case Syntactic extends DetectionLevel(2, 0.25)
  case Structural extends DetectionLevel(3, 0.35)
  case Semantic extends DetectionLevel(4, 0.20)
  case Statistical extends DetectionLevel(5, 0.10)
