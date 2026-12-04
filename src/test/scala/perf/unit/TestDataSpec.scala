package perf.unit

import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers

import scala.io.Source
import scala.util.Using

/** Catches broken test data before it turns into hundreds of KO requests. */
class TestDataSpec extends AnyFunSuite with Matchers {

  private def read(path: String): List[String] = {
    val stream = Option(getClass.getClassLoader.getResourceAsStream(path))
      .getOrElse(fail(s"$path not found under src/test/resources"))
    Using.resource(Source.fromInputStream(stream, "UTF-8"))(_.getLines().map(_.trim).filter(_.nonEmpty).toList)
  }

  private def csvRows(path: String, header: String): List[String] = {
    val lines = read(path)
    lines.head shouldBe header
    lines.tail should not be empty
    lines.tail
  }

  test("products.csv has numeric, unique product ids") {
    val ids = csvRows("data/products.csv", "productId")
    all(ids) should fullyMatch regex "\\d+"
    ids.distinct shouldBe ids
  }

  test("search-terms.csv has one non-blank term per line") {
    all(csvRows("data/search-terms.csv", "searchTerm")) should not include ","
  }

  test("users.csv has a username and a password on every line") {
    all(csvRows("data/users.csv", "username,password")) should fullyMatch regex "[^,]+,[^,]+"
  }

  test("the cart body template uses only values that the scenario saved") {
    val body = read("bodies/cart.json").mkString
    "#\\{(\\w+)\\}".r.findAllMatchIn(body).map(_.group(1)).toSet shouldBe Set("sessionId", "product")
  }
}
