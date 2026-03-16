package com.blindjudge.domain.error

sealed trait DetectionError extends Product with Serializable:
  def message: String

object DetectionError:
  final case class InvalidInput(message: String) extends DetectionError
  final case class RepositoryAccess(message: String) extends DetectionError
  final case class RepositoryClone(message: String) extends DetectionError
  final case class RepositoryInspection(message: String) extends DetectionError
  final case class AnalysisFailed(message: String) extends DetectionError
