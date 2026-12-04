package perf.integration

import org.scalatest.BeforeAndAfterAll
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers

import java.io.File
import java.nio.file.{Files, Paths}
import scala.jdk.CollectionConverters._

/** Runs the real simulations against [[StubApi]] on localhost.
  *
  * Proves, without the internet and in about half a minute, that:
  *  - every journey sends the right requests, in the right order, with the right data;
  *  - a run against a healthy API passes (exit code 0);
  *  - a wrong body or a slow API FAILS the run: the checks and assertions really bite.
  *
  * Each run starts Gatling's own entry point (`io.gatling.app.Gatling`) in a new JVM,
  * exactly like `./mvnw gatling:test` does. Settings go in as `-D` flags, which win over
  * environment variables, so a CI job that exports PROFILE=load does not leak in.
  * Console output of each run: target/gatling-it/<Simulation>.log
  */
class SimulationsAgainstStubSpec extends AnyFunSuite with Matchers with BeforeAndAfterAll {

  private val stub   = new StubApi
  private val outDir = Paths.get("target", "gatling-it")

  override def beforeAll(): Unit = {
    stub.start()
    Files.createDirectories(outDir)
  }

  override def afterAll(): Unit = stub.stop()

  /** Gatling's exit codes (io.gatling.app.cli.StatusCode). */
  private val Success          = 0
  private val AssertionsFailed = 2

  private def logOf(label: String) = new String(Files.readAllBytes(outDir.resolve(s"$label.log")), "UTF-8")

  /** Runs one simulation in a fresh JVM against the stub, set up by `breakApi`.
    * Returns Gatling's exit code; the console output goes to target/gatling-it/<label>.log
    */
  private def runSimulation(
      name: String,
      label: String = "",
      breakApi: StubApi => Unit = _ => (),
      overrides: Map[String, String] = Map.empty
  ): Int = {
    stub.reset()
    breakApi(stub)
    val settings = Map(
      "baseUrl"         -> stub.baseUrl,
      "profile"         -> "smoke",
      "users"           -> "2",
      "pauseMinMs"      -> "0",
      "pauseMaxMs"      -> "0",
      "p95Ms"           -> "250",
      "maxErrorPercent" -> "0"
    ).++(overrides).map { case (k, v) => s"-D$k=$v" }

    val java    = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    // --add-opens: the JVM flag the Gatling Maven plugin also passes (Gatling's log writer needs it)
    val command = Seq(java, "--add-opens=java.base/java.lang=ALL-UNNAMED", "-cp", System.getProperty("java.class.path")) ++ settings ++
      Seq("io.gatling.app.Gatling", "--simulation", s"perf.simulations.$name", "--results-folder", outDir.toString, "--no-reports")

    val log = outDir.resolve(s"${if (label.isEmpty) name else label}.log").toFile
    new ProcessBuilder(command.asJava).redirectErrorStream(true).redirectOutput(log).start().waitFor()
  }

  private def productDetailCalls = stub.received.asScala.count(_.path.matches("""/products/\d+"""))

  test("SmokeSimulation passes against a healthy API and calls every read endpoint") {
    runSimulation("SmokeSimulation") shouldBe Success
    stub.requests("GET", "/session") should have size 2
    stub.requests("GET", "/products") should have size 2
    productDetailCalls shouldBe 2
  }

  test("ExampleSimulation sends a search term taken from the CSV") {
    runSimulation("ExampleSimulation") shouldBe Success
    val terms = stub.requests("GET", "/products").flatMap(_.query.get("search"))
    terms should have size 2
    all(terms) should (be("bag") or be("bottle") or be("satchel") or be("pink") or be("blue"))
  }

  test("EcommerceSimulation runs the full purchase journey with session, token and cart") {
    runSimulation("EcommerceSimulation") shouldBe Success

    stub.requests("POST", "/login").map(_.body) shouldBe List.fill(2)("username=admin&password=gatling")

    val carts = stub.requests("POST", "/cart")
    carts should have size 2
    all(carts.map(_.body)) should (include(StubApi.SessionId) and include("\"quantity\":1"))

    val checkouts = stub.requests("POST", "/checkout")
    checkouts should have size 2
    all(checkouts.map(_.authorization)) shouldBe Some(StubApi.Token)
  }

  test("a 200 with the wrong body fails the run (checks look at the content, not only the status)") {
    runSimulation("SmokeSimulation", "wrong-body", _.wrongProductId = true) shouldBe AssertionsFailed
    val log = logOf("wrong-body")
    log should include("Get product")
    log should include("percentage of failed events is less than or equal to 0.0 : false")
  }

  test("a slow API fails the run (the p95 assertion breaks the build)") {
    runSimulation("SmokeSimulation", "slow-api", _.delayMs = 400) shouldBe AssertionsFailed // p95Ms = 250
    logOf("slow-api") should include("95th percentile of response time is less than 250.0 : false")
  }

  test("a failed checkout fails the run even when the global error budget is not spent (per-request SLO)") {
    val code = runSimulation("EcommerceSimulation", "failed-checkout", _.failCheckout = true, Map("maxErrorPercent" -> "50"))
    code shouldBe AssertionsFailed
    val log = logOf("failed-checkout")
    log should include("percentage of failed events is less than or equal to 50.0 : true")
    log should include("Checkout: count of failed events is 0.0 : false")
  }

  test("the stub itself rejects what the real API rejects") {
    // Guards the guard: if the stub accepted anything, the tests above would prove nothing.
    stub.reset()
    val client = java.net.http.HttpClient.newHttpClient()
    def post(path: String, body: String, auth: Option[String] = None): Int = {
      val req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(stub.baseUrl + path))
        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
      auth.foreach(a => req.header("Authorization", a))
      client.send(req.build(), java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()
    }
    post("/login", "username=admin&password=wrong") shouldBe 401
    post("/cart", "{}") shouldBe 400
    post("/checkout", "{}") shouldBe 401
    post("/checkout", "{}", Some(StubApi.Token)) shouldBe 200
    new File(outDir.toFile, "SmokeSimulation.log") should exist
  }
}
