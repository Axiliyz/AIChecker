package com.blindjudge.domain.syntax

/** Tagless Final typeclass for bifunctor effect types F[Error, Result].
 *
 *  Constraining F with BifunctorMonad gives ports and abstract services the
 *  minimum vocabulary they need to compose F-values without knowing whether F
 *  is ZIO, EitherT, or any other bifunctor monad.
 *
 *  Production binding: F = [E, A] =>> zio.IO[E, A]
 */
trait BifunctorMonad[F[_, _]]:
  def pure[E, A](a: A): F[E, A]
  def flatMap[E, A, B](fa: F[E, A])(f: A => F[E, B]): F[E, B]
  def raiseError[E, A](e: E): F[E, A]
  def mapError[E1, E2, A](fa: F[E1, A])(f: E1 => E2): F[E2, A]

object BifunctorMonad:
  def apply[F[_, _]](using ev: BifunctorMonad[F]): BifunctorMonad[F] = ev

  extension [F[_, _], E, A](fa: F[E, A])(using F: BifunctorMonad[F])
    def map[B](f: A => B): F[E, B]       = F.flatMap(fa)(a => F.pure(f(a)))
    def flatMap[B](f: A => F[E, B]): F[E, B] = F.flatMap(fa)(f)
    def mapError[E2](f: E => E2): F[E2, A] = F.mapError(fa)(f)
