package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.syntax.BifunctorMonad
import java.nio.file.Path

/** Tagless Final: parameterised over a bifunctor F[Error, Result].
 *  Production binding: F = [E, A] =>> zio.IO[E, A]
 */
trait RepositoryMaterializerPort[F[_, _]: BifunctorMonad]:
  def materialize(source: RepositorySource): F[DetectionError, Path]
