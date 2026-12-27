package com.patson.init

import com.patson.data.{AirportSource, CitySource, CountrySource}
import com.patson.model._

import scala.concurrent.Await
import scala.concurrent.duration.Duration

/**
  * Gives the airports without population in an existing game the town in airport-towns.csv. Everything else in the game stays as it is, so this
  * can run on a game in progress, and again after adding towns to the file. New games get the towns from GeoDataGenerator
  */
object AirportTownPatcher extends App {
  patchAirportTowns()
  Await.result(actorSystem.terminate(), Duration.Inf)

  def patchAirportTowns() : Unit = {
    val towns = AdditionalLoader.loadAirportTowns(GeoDataGenerator.getIncomeInfo())
    val airportsBefore = AirportSource.loadAllAirports(fullLoad = false, loadFeatures = true)

    val updates = airportsBefore.filter(_.basePopulation == 0).flatMap { airport =>
      towns.get(airport.iata).map(town => (airport.copy(baseIncome = town.income, basePopulation = town.population), List((town, 1.0))))
    }
    CitySource.saveCities(updates.flatMap(_._2.map(_._1)))
    AirportSource.updateAirportPopulations(updates)
    println(s"Updated the population of ${updates.length} airports")

    //the new populations change which towns are isolated, also around those that are now big enough to be a hub
    val updatedAirports = updates.map { case (airport, _) => (airport.id, airport) }.toMap
    val airportsAfter = airportsBefore.map(airport => updatedAirports.getOrElse(airport.id, airport))
    val isolationChanges = airportsBefore.zip(airportsAfter).flatMap { case (before, after) =>
      val newLevel = IsolatedAirportPatcher.getIsolationLevel(after, airportsAfter)
      if (newLevel != IsolatedAirportPatcher.getIsolationLevel(before, airportsBefore)) Some((before, newLevel)) else None
    }
    isolationChanges.foreach { case (airport, newLevel) =>
      val otherFeatures = airport.getFeatures().filter(_.featureType != AirportFeatureType.ISOLATED_TOWN)
      val isolation = if (newLevel > 0) List(AirportFeature(AirportFeatureType.ISOLATED_TOWN, newLevel)) else List.empty
      AirportSource.updateAirportFeatures(airport.id, otherFeatures ++ isolation)
      println(s"Isolation of ${airport.iata} is now $newLevel")
    }

    val addedPopulation = updates.map(_._1).groupBy(_.countryCode).view.mapValues(_.map(_.basePopulation).sum).toMap
    CountrySource.updateCountries(CountrySource.loadAllCountries().flatMap { country =>
      addedPopulation.get(country.countryCode).map(added => country.copy(airportPopulation = (country.airportPopulation + added).toInt))
    })
  }
}
