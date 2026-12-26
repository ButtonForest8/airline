package controllers

import com.patson.data.{AirlineSource, AllianceSource, CountrySource}
import com.patson.model.{Airline, Airport, Alliance, Country}
import com.patson.util.AirlineCache
import controllers.TextSearch.Field

import scala.collection.concurrent.TrieMap

case class AirportSearchResult(airport : Airport, score : Int)
case class CountrySearchResult(country : Country, score : Int)
case class ZoneSearchResult(zone : String, name : String, score : Int)
/** @param previousNames former names of the airline that match the search */
case class AirlineSearchResult(airline : Airline, previousNames : List[String], score : Int)
case class AllianceSearchResult(allianceId : Int, allianceName : String, score : Int)

/**
  * Finds airports, countries, zones, airlines and alliances by name or code. Everything is searched in memory.
  */
object SearchUtil {
  private val MAX_PLACES = 100
  private val MAX_AIRLINES = 10
  private val MAX_ALLIANCES = 10

  /** An entry with its fields prepared, as that is slower than the search itself */
  private case class Entry[T](value : T, fields : Seq[Field])

  private case class AirlineNames(airlineId : Int, previousNames : List[String])

  private lazy val airports : List[Entry[Airport]] = cachedAirportsByPower.map { airport =>
    Entry(airport, Seq(Field.code(airport.iata, 10), Field.name(airport.city, 2), Field.name(airport.name, 1)))
  }

  private lazy val countries : List[Entry[Country]] = CountrySource.loadAllCountries().map { country =>
    Entry(country, Seq(Field.code(country.countryCode, 10), Field.name(country.name, 1)))
  }

  private val zones : List[Entry[(String, String)]] = List(
    "AS" -> "Asia",
    "OC" -> "Oceania",
    "AF" -> "Africa",
    "EU" -> "Europe",
    "NA" -> "North America",
    "SA" -> "South America"
  ).map { case (zone, name) =>
    Entry((zone, name), Seq(Field.code(zone, 10), Field.name(name, 1)))
  }

  /** By airline ID. Loaded on the first search, then kept up to date by updateAirline */
  private lazy val airlines : TrieMap[Int, Entry[AirlineNames]] =
    TrieMap.from(AirlineSource.loadAllAirlines().map(airline => airline.id -> toEntry(airline)))

  /** None if it has to be loaded from the database */
  private var alliances : Option[List[Entry[Alliance]]] = None
  private val alliancesLock = new Object

  private def toEntry(airline : Airline) : Entry[AirlineNames] = {
    val previousNames = airline.previousNames.filterNot(_.equalsIgnoreCase(airline.name)).distinct
    Entry(AirlineNames(airline.id, previousNames),
      Seq(Field.name(airline.name, 3), Field.code(airline.getAirlineCode(), 3)) ++ previousNames.map(Field.name(_, 2)))
  }

  /** To be called when an airline is new, or changed its name or code */
  def updateAirline(airline : Airline) : Unit = {
    airlines.put(airline.id, toEntry(airline))
  }

  /** To be called when alliances were added or removed */
  def refreshAlliances() : Unit = alliancesLock.synchronized {
    alliances = None
  }

  private def getAlliances() : List[Entry[Alliance]] = alliancesLock.synchronized {
    alliances.getOrElse {
      val loaded = AllianceSource.loadAllAlliances().map(alliance => Entry(alliance, Seq(Field.name(alliance.name, 1))))
      alliances = Some(loaded)
      loaded
    }
  }

  def searchAirport(input : String) : List[AirportSearchResult] = {
    TextSearch.search(input, airports, MAX_PLACES)(_.fields)(_.value.power).map {
      case (entry, score) => AirportSearchResult(entry.value, score)
    }
  }

  def searchCountry(input : String) : List[CountrySearchResult] = {
    TextSearch.search(input, countries, MAX_PLACES)(_.fields)(_.value.airportPopulation).map {
      case (entry, score) => CountrySearchResult(entry.value, score)
    }
  }

  def searchZone(input : String) : List[ZoneSearchResult] = {
    TextSearch.search(input, zones, MAX_PLACES)(_.fields)(_.value._1).map {
      case (Entry((zone, name), _), score) => ZoneSearchResult(zone, name, score)
    }
  }

  def searchAirline(input : String) : List[AirlineSearchResult] = {
    TextSearch.search(input, airlines.values, MAX_AIRLINES)(_.fields)(-_.value.airlineId).flatMap { //oldest airline first
      case (Entry(AirlineNames(airlineId, previousNames), _), score) =>
        AirlineCache.getAirline(airlineId).map { airline => //none if it was deleted
          AirlineSearchResult(airline, previousNames.filter(name => TextSearch.score(input, Seq(Field.name(name, 1))).isDefined), score)
        }
    }
  }

  def searchAlliance(input : String) : List[AllianceSearchResult] = {
    TextSearch.search(input, getAlliances(), MAX_ALLIANCES)(_.fields)(-_.value.id).map { //oldest alliance first
      case (entry, score) => AllianceSearchResult(entry.value.id, entry.value.name, score)
    }
  }
}
