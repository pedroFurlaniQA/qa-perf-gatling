package perf.unit

import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import perf.config.{LoadProfile, TestConfig}

import scala.concurrent.duration._

class TestConfigSpec extends AnyFunSuite with Matchers {

  private def config(values: (String, String)*): TestConfig = TestConfig.from(values.toMap.get)

  test("defaults are a safe 1-user smoke run against the demo API") {
    val c = config()
    c.baseUrl shouldBe "https://api-ecomm.gatling.io"
    c.profile shouldBe LoadProfile.Smoke
    c.users shouldBe 1
    c.rate shouldBe 2.0
    c.ramp shouldBe 10.seconds
    c.duration shouldBe 30.seconds
    c.p95Ms shouldBe 3000
    c.maxErrorPercent shouldBe 1.0
  }

  test("every value can be overridden") {
    val c = config(
      "baseUrl"         -> "http://localhost:8080/",
      "profile"         -> "LOAD",
      "users"           -> "20",
      "rate"            -> "7.5",
      "rampSeconds"     -> "5",
      "durationSeconds" -> "120",
      "pauseMinMs"      -> "0",
      "pauseMaxMs"      -> "0",
      "p95Ms"           -> "800",
      "maxErrorPercent" -> "0"
    )
    c.baseUrl shouldBe "http://localhost:8080" // trailing slash removed
    c.profile shouldBe LoadProfile.Load       // case-insensitive
    c.users shouldBe 20
    c.rate shouldBe 7.5
    c.ramp shouldBe 5.seconds
    c.duration shouldBe 120.seconds
    c.pauseMin shouldBe Duration.Zero
    c.p95Ms shouldBe 800
    c.maxErrorPercent shouldBe 0.0
  }

  test("blank values fall back to the default (empty Jenkins parameter)") {
    config("users" -> "  ", "profile" -> "").users shouldBe 1
  }

  test("a value that is not a number names the key and the value") {
    val error = intercept[IllegalArgumentException](config("users" -> "ten"))
    error.getMessage should include("'users'")
    error.getMessage should include("'ten'")
  }

  test("an unknown profile lists the valid ones") {
    val error = intercept[IllegalArgumentException](config("profile" -> "soak"))
    error.getMessage should include("smoke, load, stress, spike")
  }

  test("impossible combinations are rejected before the run starts") {
    an[IllegalArgumentException] should be thrownBy config("users" -> "0")
    an[IllegalArgumentException] should be thrownBy config("rate" -> "-1")
    an[IllegalArgumentException] should be thrownBy config("baseUrl" -> "api-ecomm.gatling.io")
    an[IllegalArgumentException] should be thrownBy config("pauseMinMs" -> "2000", "pauseMaxMs" -> "100")
    an[IllegalArgumentException] should be thrownBy config("maxErrorPercent" -> "101")
  }

  test("environment variable names are the UPPER_SNAKE_CASE of the key") {
    TestConfig.envName("baseUrl") shouldBe "BASE_URL"
    TestConfig.envName("durationSeconds") shouldBe "DURATION_SECONDS"
    TestConfig.envName("p95Ms") shouldBe "P95_MS"
    TestConfig.envName("users") shouldBe "USERS"
  }

  test("summary shows what will run, for the console and CI logs") {
    config("profile" -> "stress").summary should (include("profile=stress") and include("p95<3000ms"))
  }
}
