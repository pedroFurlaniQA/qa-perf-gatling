package perf.config

import scala.concurrent.duration._
import scala.util.Try

/** Every knob of a run, in one place.
  *
  * Each value is read from, in this order:
  *   1. a JVM system property  (`-Dusers=10`)
  *   2. an environment variable (`USERS=10`, the name in UPPER_SNAKE_CASE)
  *   3. the default below
  *
  * A bad value fails the run before any request is sent, with a message that says which one.
  */
final case class TestConfig(
    baseUrl: String,
    profile: LoadProfile,
    users: Int,
    rate: Double,
    ramp: FiniteDuration,
    duration: FiniteDuration,
    pauseMin: FiniteDuration,
    pauseMax: FiniteDuration,
    p95Ms: Int,
    maxErrorPercent: Double
) {
  require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://"), s"baseUrl must start with http:// or https://, got '$baseUrl'")
  require(users > 0, s"users must be > 0, got $users")
  require(rate > 0, s"rate must be > 0, got $rate")
  require(pauseMin <= pauseMax, s"pauseMinMs ($pauseMin) must be <= pauseMaxMs ($pauseMax)")
  require(p95Ms > 0, s"p95Ms must be > 0, got $p95Ms")
  require(maxErrorPercent >= 0 && maxErrorPercent <= 100, s"maxErrorPercent must be between 0 and 100, got $maxErrorPercent")

  def summary: String =
    s"profile=${profile.name} baseUrl=$baseUrl users=$users rate=$rate/s ramp=${ramp.toSeconds}s " +
      s"duration=${duration.toSeconds}s pause=${pauseMin.toMillis}-${pauseMax.toMillis}ms " +
      s"assert[p95<${p95Ms}ms, errors<=$maxErrorPercent%]"
}

object TestConfig {

  /** Config for the current JVM: system properties first, then environment variables. */
  lazy val current: TestConfig = from(key => sys.props.get(key).orElse(sys.env.get(envName(key))))

  /** Pure version, so unit tests can feed any map of values. */
  def from(lookup: String => Option[String]): TestConfig = {
    def string(key: String, default: String): String =
      lookup(key).map(_.trim).filter(_.nonEmpty).getOrElse(default)

    def parsed[A](key: String, default: A)(parse: String => A): A =
      lookup(key).map(_.trim).filter(_.nonEmpty) match {
        case None        => default
        case Some(value) =>
          Try(parse(value)).fold(e => throw new IllegalArgumentException(s"Invalid value for '$key': '$value' (${e.getMessage})", e), identity)
      }

    def int(key: String, default: Int): Int                = parsed(key, default)(_.toInt)
    def seconds(key: String, default: Int): FiniteDuration = int(key, default).seconds
    def millis(key: String, default: Int): FiniteDuration  = int(key, default).millis

    TestConfig(
      baseUrl = string("baseUrl", "https://api-ecomm.gatling.io").stripSuffix("/"),
      profile = parsed("profile", LoadProfile.Smoke: LoadProfile)(LoadProfile.parse),
      users = int("users", 1),
      rate = parsed("rate", 2.0)(_.toDouble),
      ramp = seconds("rampSeconds", 10),
      duration = seconds("durationSeconds", 30),
      pauseMin = millis("pauseMinMs", 500),
      pauseMax = millis("pauseMaxMs", 1500),
      p95Ms = int("p95Ms", 3000),
      maxErrorPercent = parsed("maxErrorPercent", 1.0)(_.toDouble)
    )
  }

  /** `durationSeconds` -> `DURATION_SECONDS` */
  def envName(key: String): String =
    key.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase
}
