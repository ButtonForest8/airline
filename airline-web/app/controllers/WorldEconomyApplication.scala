package controllers

import com.patson.data._
import com.patson.model.PassengerType
import com.patson.model.economy.{EconomyPhase, WorldEconomy}
import com.patson.model.news.{News, NewsCategory}
import com.patson.model.oil.OilPrice
import com.patson.util.AirlineCache
import play.api.libs.json._
import play.api.mvc._

import javax.inject.Inject

/** The state of the world and the weekly bulletin. The same for every player */
class WorldEconomyApplication @Inject()(cc : ControllerComponents) extends AbstractController(cc) {
  private val CHART_WEEKS = 156
  private val BULLETIN_WEEKS = 104

  /** in % above or below normal, with one decimal */
  private def change(factor : Double) : Double = Math.round((factor - 1) * 1000) / 10.0

  private def levels(economy : WorldEconomy) : JsObject = Json.obj(
    "index" -> Math.round(economy.index * 10) / 10.0,
    "business" -> change(economy.demandFactor(PassengerType.BUSINESS)),
    "tourist" -> change(economy.demandFactor(PassengerType.TOURIST)),
    "fares" -> change(economy.fareLevel)
  )

  def getWorldEconomy() = Action {
    val currentCycle = CycleSource.loadCycle()
    val economy = WorldEconomySource.loadForCycle(currentCycle)
    val fromCycle = currentCycle - CHART_WEEKS
    val oilPrices = OilSource.loadOilPricesFromCycle(fromCycle).map(price => price.cycle -> price.price).toMap
    val interestRates = BankSource.loadLoanInterestRatesFromCycle(fromCycle).map(rate => rate.cycle -> rate.annualRate).toMap

    val shock = economy.shock.map { shock =>
      Json.obj("label" -> shock.kind.label, "description" -> shock.kind.description, "weeks" -> (currentCycle - shock.startCycle + 1))
    }
    val history = WorldEconomySource.loadFrom(fromCycle).filter(_.cycle <= currentCycle).map { week =>
      levels(week) ++ Json.obj("cycle" -> week.cycle, "phase" -> week.phase.label, "oilPrice" -> oilPrices.get(week.cycle), "interestRate" -> interestRates.get(week.cycle))
    }

    Ok(Json.obj(
      "cycle" -> currentCycle,
      "phase" -> economy.phase.label,
      "description" -> economy.phase.description,
      "isDownturn" -> economy.phase.isDownturn,
      "isWeak" -> (economy.phase.isDownturn || economy.phase == EconomyPhase.Slowdown),
      "shock" -> shock,
      "current" -> levels(economy),
      "normalOilPrice" -> OilPrice.DEFAULT_PRICE,
      "creditStress" -> economy.creditStress,
      "history" -> history,
      "news" -> NewsSource.load(currentCycle - BULLETIN_WEEKS, currentCycle).map(toJson)
    ))
  }

  /** the last headline that matters to airlines, so that the menu can point out that there is one */
  def getLatestImportantNews() = Action {
    val currentCycle = CycleSource.loadCycle()
    val latest = NewsSource.load(currentCycle - 4, currentCycle).find(news => news.category != NewsCategory.WORLD && news.detail.isDefined)
    Ok(Json.toJson(latest.map(toJson)))
  }

  private def toJson(news : News) : JsObject = Json.obj(
    "id" -> news.id,
    "cycle" -> news.cycle,
    "category" -> news.category.toString,
    "headline" -> news.headline,
    "detail" -> news.detail,
    "airlineId" -> news.airlineId,
    "airlineName" -> news.airlineId.flatMap(AirlineCache.getAirline(_)).map(_.name)
  )
}
