package perf.config

import io.gatling.core.Predef._
import io.gatling.core.controller.inject.open.OpenInjectionStep

import scala.concurrent.duration._

/** The shape of the load. Picked at run time with `-Dprofile=<name>`, so one simulation
  * covers smoke, load, stress and spike tests without copy-paste.
  */
sealed abstract class LoadProfile(val name: String, val description: String) {
  def injection(config: TestConfig): Seq[OpenInjectionStep]
}

object LoadProfile {

  /** `users` virtual users at once. Answers "does it work at all?" */
  case object Smoke extends LoadProfile("smoke", "users at once, one pass") {
    def injection(c: TestConfig): Seq[OpenInjectionStep] =
      Seq(atOnceUsers(c.users))
  }

  /** Ramp up to `rate` new users/s, then hold it. Answers "does it hold the expected traffic?" */
  case object Load extends LoadProfile("load", "ramp to rate, then hold for duration") {
    def injection(c: TestConfig): Seq[OpenInjectionStep] =
      Seq(
        rampUsersPerSec(0).to(c.rate).during(c.ramp),
        constantUsersPerSec(c.rate).during(c.duration)
      )
  }

  /** 4 steps of +`rate` users/s each. Answers "where does it start to break?" */
  case object Stress extends LoadProfile("stress", "4 increasing steps of rate users/s") {
    val Steps = 4
    def injection(c: TestConfig): Seq[OpenInjectionStep] =
      Seq(
        incrementUsersPerSec(c.rate)
          .times(Steps)
          .eachLevelLasting(c.duration / Steps.toLong)
          .separatedByRampsLasting(c.ramp)
          .startingFrom(c.rate)
      )
  }

  /** Steady `rate`, a burst of `users` in 10 s, then steady again. Answers "does it recover?" */
  case object Spike extends LoadProfile("spike", "steady rate, burst of users, recovery") {
    def injection(c: TestConfig): Seq[OpenInjectionStep] =
      Seq(
        constantUsersPerSec(c.rate).during(c.ramp),
        stressPeakUsers(c.users).during(10.seconds),
        constantUsersPerSec(c.rate).during(c.duration)
      )
  }

  val all: Seq[LoadProfile] = Seq(Smoke, Load, Stress, Spike)

  def parse(value: String): LoadProfile =
    all
      .find(_.name.equalsIgnoreCase(value.trim))
      .getOrElse(throw new IllegalArgumentException(s"unknown profile, use one of: ${all.map(_.name).mkString(", ")}"))
}
