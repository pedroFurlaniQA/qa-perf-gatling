package perf.integration

import com.sun.net.httpserver.{HttpExchange, HttpServer}

import java.net.{InetSocketAddress, URLDecoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters._

/** In-memory copy of the demo e-commerce API contract, on a random localhost port.
  *
  * Built only on the JDK HTTP server: no extra dependency, starts in milliseconds.
  * It answers exactly like https://api-ecomm.gatling.io (same paths, payloads and status
  * codes), records every request, and can be switched into failure modes so tests can
  * prove that the simulations really detect a broken API.
  */
final class StubApi {

  import StubApi._

  /** Every request received, in order. */
  val received = new ConcurrentLinkedQueue[Received]()

  /** Failure modes, switched by the tests. */
  @volatile var wrongProductId: Boolean = false
  @volatile var delayMs: Int            = 0
  @volatile var failCheckout: Boolean   = false

  private val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
  server.createContext("/", (exchange: HttpExchange) => handle(exchange))

  def start(): this.type = { server.start(); this }
  def stop(): Unit       = server.stop(0)
  def baseUrl: String    = s"http://127.0.0.1:${server.getAddress.getPort}"

  def reset(): Unit = {
    received.clear()
    wrongProductId = false
    delayMs = 0
    failCheckout = false
  }

  def requests(method: String, path: String): List[Received] =
    received.asScala.filter(r => r.method == method && r.path == path).toList

  private def handle(exchange: HttpExchange): Unit = {
    val method = exchange.getRequestMethod
    val path   = exchange.getRequestURI.getPath
    val query  = Option(exchange.getRequestURI.getRawQuery).map(form).getOrElse(Map.empty)
    val body   = new String(exchange.getRequestBody.readAllBytes(), UTF_8)
    val auth   = Option(exchange.getRequestHeaders.getFirst("Authorization"))
    received.add(Received(method, path, query, body, auth))

    if (delayMs > 0) Thread.sleep(delayMs.toLong)

    val (status, json) = (method, path) match {
      case ("GET", "/session") =>
        200 -> s"""{"message":"Session created","sessionId":"$SessionId"}"""

      case ("POST", "/login") =>
        val f = form(body)
        if (f.get("username").contains("admin") && f.get("password").contains("gatling"))
          200 -> s"""{"message":"Login successful","accessToken":"$Token"}"""
        else 401 -> """{"message":"Wrong username or password"}"""

      case ("GET", "/products") =>
        val term  = query.get("search").map(_.toLowerCase)
        val found = Products.filter(p => term.forall(t => p.name.toLowerCase.contains(t)))
        200 -> s"""{"products":[${found.map(_.json).mkString(",")}],"totalPages":1}"""

      case ("GET", ProductPath(id)) =>
        Products.find(_.id == id.toInt) match {
          case Some(p) if wrongProductId => 200 -> p.copy(id = p.id + 100).json
          case Some(p)                   => 200 -> p.json
          case None                      => 404 -> """{"message":"Product not found"}"""
        }

      case ("POST", "/cart") =>
        if (s""""sessionId"\\s*:\\s*"$SessionId"""".r.findFirstIn(body).isDefined && """"cart"\s*:\s*\[\{""".r.findFirstIn(body).isDefined)
          200 -> s"""{"message":"Cart updated","cart":${cartOf(body)}}"""
        else 400 -> """{"message":"sessionId and cart are required"}"""

      case ("POST", "/checkout") =>
        if (failCheckout) 500 -> """{"message":"Internal Server Error","error":{}}"""
        else if (auth.contains(Token)) 200 -> s"""{"message":"Checkout completed","order":${cartOf(body)}}"""
        else 401 -> """{"message":"User is unauthenticated"}"""

      case _ =>
        404 -> """{"message":"Not found"}"""
    }

    val bytes = json.getBytes(UTF_8)
    exchange.getResponseHeaders.add("Content-Type", "application/json")
    exchange.sendResponseHeaders(status, bytes.length.toLong)
    exchange.getResponseBody.write(bytes)
    exchange.close()
  }
}

object StubApi {

  val SessionId = "stub-session"
  val Token     = "stub-token"

  final case class Received(method: String, path: String, query: Map[String, String], body: String, authorization: Option[String])

  final case class Product(id: Int, name: String, color: String, price: Int) {
    def json: String = s"""{"id":$id,"name":"$name","color":"$color","price":$price,"quantity":1}"""
  }

  /** Same catalogue shape as the real API, with names that match data/search-terms.csv. */
  val Products: Seq[Product] = Seq(
    Product(0, "Pink Throwback Hip Bag", "Pink", 32),
    Product(1, "Blue Stuff Satchel", "Blue", 90),
    Product(2, "Black Earthen Bottle", "Black", 25),
    Product(3, "White Earthen Bottle", "White", 25),
    Product(4, "Black Satchel", "Black", 90),
    Product(5, "Blue Throwback Hip Bag", "Blue", 32),
    Product(6, "Pink Earthen Bottle", "Pink", 25),
    Product(7, "Red Earthen Bottle", "Red", 25)
  )

  private val ProductPath = """/products/(\d+)""".r

  private def cartOf(body: String): String =
    """"cart":\s*(\[.*\])""".r.findFirstMatchIn(body).map(_.group(1)).getOrElse("[]")

  private def form(raw: String): Map[String, String] =
    raw
      .split("&")
      .toSeq
      .flatMap(_.split("=", 2) match {
        case Array(k, v) => Some(URLDecoder.decode(k, UTF_8) -> URLDecoder.decode(v, UTF_8))
        case _           => None
      })
      .toMap
}
