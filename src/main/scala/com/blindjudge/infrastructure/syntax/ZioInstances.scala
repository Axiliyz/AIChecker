package com.blindjudge.infrastructure.syntax

import com.blindjudge.domain.syntax.BifunctorMonad
import zio.IO
import zio.ZIO

/** ZIO production binding for the BifunctorMonad typeclass.
 *  Import this given wherever a concrete ZIO class extends a port constrained by BifunctorMonad.
 */
given zioIsBifunctorMonad: BifunctorMonad[[E, A] =>> IO[E, A]] with
  def pure[E, A](a: A): IO[E, A]                             = ZIO.succeed(a)
  def flatMap[E, A, B](fa: IO[E, A])(f: A => IO[E, B]): IO[E, B] = fa.flatMap(f)
  def raiseError[E, A](e: E): IO[E, A]                       = ZIO.fail(e)
  def mapError[E1, E2, A](fa: IO[E1, A])(f: E1 => E2): IO[E2, A] = fa.mapError(f)
