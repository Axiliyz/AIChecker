package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.syntax.BifunctorMonad
import java.nio.file.Path

/** Tagless Final: parameterised over a bifunctor F[Error, Result].
 *  Production binding: F = [E, A] =>> zio.IO[E, A]
 */
trait SnapshotLoaderPort[F[_, _]: BifunctorMonad]:
  def load(root: Path): F[DetectionError, RepositorySnapshot]
