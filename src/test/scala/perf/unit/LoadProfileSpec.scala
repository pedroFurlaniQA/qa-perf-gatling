package perf.unit

import io.gatling.core.controller.inject.open._
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import perf.config.{LoadProfile, TestConfig}

class LoadProfileSpec extends AnyFunSuite with Matchers {

  private val config = TestConfig.from(Map("users" -> "5", "rate" -> "3", "rampSeconds" -> "10", "durationSeconds" -> "60").get)

  private def stepNames(profile: LoadProfile) = profile.injection(config).map(_.getClass.getSimpleName)

  test("smoke sends all users at once") {
    LoadProfile.Smoke.injection(config) shouldBe Seq(AtOnceOpenInjection(5))
  }

  test("load ramps up, then holds the rate") {
    stepNames(LoadProfile.Load) shouldBe Seq("RampRateOpenInjection", "ConstantRateOpenInjection")
  }

  test("stress is a single staircase step") {
    stepNames(LoadProfile.Stress) shouldBe Seq("StairsUsersPerSecCompositeStep")
  }

  test("spike is steady, burst, steady") {
    stepNames(LoadProfile.Spike) shouldBe Seq("ConstantRateOpenInjection", "HeavisideOpenInjection", "ConstantRateOpenInjection")
  }

  test("every profile can be picked by its name") {
    LoadProfile.all.foreach(p => LoadProfile.parse(p.name) shouldBe p)
    LoadProfile.all.map(_.name).distinct should have size LoadProfile.all.size.toLong
  }
}
