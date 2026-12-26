package controllers

import controllers.TextSearch.Field
import org.specs2.mutable.Specification

class TextSearchSpec extends Specification {
  private case class Place(iata : String, city : String, name : String, power : Int)

  private val oslo = Place("OSL", "Oslo", "Oslo Gardermoen Airport", 50)
  private val tromso = Place("TOS", "Tromsø", "Tromsø Airport", 10)
  private val stJohns = Place("YYT", "St. John's", "St. John's International Airport", 20)
  private val saoPaulo = Place("GRU", "São Paulo", "Guarulhos International Airport", 90)
  private val newYork = Place("JFK", "New York", "John F Kennedy International Airport", 100)
  private val york = Place("THV", "York", "York Airport", 1)
  private val sanDiego = Place("SAN", "San Diego", "San Diego International Airport", 60)
  private val sanFrancisco = Place("SFO", "San Francisco", "San Francisco International Airport", 95)
  private val places = List(oslo, tromso, stJohns, saoPaulo, newYork, york, sanDiego, sanFrancisco)

  private def search(input : String, limit : Int = 100) = TextSearch.search(input, places, limit) { place =>
    Seq(Field.code(place.iata, 10), Field.name(place.city, 2), Field.name(place.name, 1))
  }(_.power).map(_._1)

  "search" should {
    "find a code in any case" in {
      search("OSL").head === oslo
      search("osl").head === oslo
      search("jfk") === List(newYork)
    }
    "not match part of a code" in {
      search("jf") === Nil
    }
    "find the start of any word" in {
      search("gard") === List(oslo)
      search("oslo gard") === List(oslo)
      search("ardermoen") === Nil
    }
    "find words spread over several fields" in {
      search("paulo guarulhos") === List(saoPaulo)
      search("oslo guarulhos") === Nil
    }
    "ignore accents" in {
      search("tromso") === List(tromso)
      search("Tromsø") === List(tromso)
      search("sao paulo") === List(saoPaulo)
    }
    "ignore punctuation" in {
      search("st johns") === List(stJohns)
      search("St. John's") === List(stJohns)
      search("st. john’s") === List(stJohns)
    }
    "put codes first, then larger places" in {
      search("san") === List(sanDiego, sanFrancisco)
      search("san ") === List(sanDiego, sanFrancisco)
    }
    "put exact names before larger places" in {
      search("york") === List(york, newYork)
    }
    "find nothing without letters or digits" in {
      search("") === Nil
      search("...") === Nil
    }
    "respect the limit" in {
      search("airport", 2) === List(newYork, sanFrancisco)
    }
  }
}
