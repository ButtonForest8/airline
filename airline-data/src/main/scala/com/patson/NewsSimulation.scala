package com.patson

import com.patson.data._
import com.patson.model.Airline
import com.patson.model.bank.{CreditRating, Protection}
import com.patson.model.economy.WorldEconomy
import com.patson.model.news._

import scala.util.Random

/**
 * Writes the weekly bulletin: one or two headlines, mostly nonsense. Anything that matters to airlines comes first
 */
object NewsSimulation {
  /** nobody cares about the payments of a small airline */
  val LARGE_AIRLINE_REVENUE = 100_000_000L
  private val HISTORY_WEEKS = 156
  private val WEEKS_BETWEEN_PRICE_REPORTS = 8
  private val WEEKS_BETWEEN_RUMOURS = 26
  private val MAX_SERIOUS_NEWS = 4
  private val MIN_CITY_POPULATION = 2_000_000
  /** people there have other worries than escaped alpacas */
  private val COUNTRIES_WITHOUT_JOKES = Set("AF", "CD", "HT", "IL", "IQ", "IR", "LB", "LY", "ML", "MM", "PS", "RU", "SD", "SO", "SS", "SY", "UA", "YE")

  def simulate(cycle: Int): Unit = {
    val history = NewsSource.load(cycle - HISTORY_WEEKS, cycle)
    val economy = WorldEconomySource.loadForCycle(cycle)

    val airlineNews = reportAirlines(cycle, history)
    val serious = (reportEconomy(WorldEconomySource.loadForCycle(cycle - 1), economy) ++ reportPrices(cycle, economy, history) ++ airlineNews)
      .take(MAX_SERIOUS_NEWS)

    val fillers = serious.size match {
      case 0 => 1 + Random.nextInt(2)
      case 1 => Random.nextInt(2)
      case _ => 0
    }
    NewsSource.save(serious ++ writeFillers(cycle, fillers, economy, history))
    NewsSource.deleteBefore(cycle - HISTORY_WEEKS)
  }

  private def reportEconomy(before: WorldEconomy, now: WorldEconomy): List[News] = {
    val phase = Option.when(now.phase != before.phase)(Headlines.ofPhase(before.phase, now))
    val shock = (before.shock, now.shock) match {
      case (None, Some(started)) => Some(Headlines.ofShockStart(started))
      case (Some(ended), None) => Some(Headlines.ofShockEnd(now.cycle, ended))
      case _ => None
    }
    (shock ++ phase).toList
  }

  private def reportPrices(cycle: Int, economy: WorldEconomy, history: List[News]): List[News] = {
    def isRecent(kind: String) = history.exists(news => news.source.startsWith(kind) && news.cycle > cycle - WEEKS_BETWEEN_PRICE_REPORTS)

    val oil = for {
      now <- OilSource.loadOilPriceByCycle(cycle)
      before <- OilSource.loadOilPriceByCycle(cycle - 4)
      if economy.shock.isEmpty && !isRecent("oil:") && !isRecent("shock") && Math.abs(now.price / before.price - 1) >= 0.12
    } yield Headlines.ofOilPrice(cycle, now.price, before.price)

    val rate = for {
      now <- BankSource.loadLoanInterestRateByCycle(cycle)
      last <- BankSource.loadLoanInterestRateByCycle(cycle - 1)
      before <- BankSource.loadLoanInterestRateByCycle(cycle - WEEKS_BETWEEN_PRICE_REPORTS)
      change = now.annualRate - before.annualRate
      if !isRecent("rate:") && change.abs >= BigDecimal("0.004") && (now.annualRate - last.annualRate) * change > 0
    } yield Headlines.ofInterestRate(cycle, isCut = change < 0)

    (oil ++ rate).toList
  }

  private def isLarge(airlineId: Int, cycle: Int): Boolean =
    CreditSource.loadStanding(airlineId, cycle).profile.annualRevenue >= LARGE_AIRLINE_REVENUE

  /** once the bulletin has reported a filing it also tells how that ends, even if the airline has shrunk by then */
  private def hasBegun(protection: Protection, history: List[News]): Boolean =
    history.exists(_.source == s"filed:${protection.airlineId}:${protection.filedCycle}")

  private def reportAirlines(cycle: Int, history: List[News]): List[News] = {
    val lastWeek = cycle - 1 //players act during the week, so what they did since the last bulletin has the number of last week
    val reported = history.map(_.source).toSet
    val names = AirlineSource.loadAllAirlines(false).filterNot(_.isGenerated).map(airline => airline.id -> airline.name).toMap
    val protections = InsolvencySource.loadAllProtections()

    val court = protections.values.toList.collect {
      case protection if protection.emergedCycle.exists(_ >= lastWeek) && names.contains(protection.airlineId) =>
        AirlineNews.emerged(protection.airlineId, names(protection.airlineId), cycle, protection.filedCycle)
      case protection if protection.isActive && protection.filedCycle >= lastWeek && names.contains(protection.airlineId) =>
        AirlineNews.filed(protection.airlineId, names(protection.airlineId), cycle, protection.filedCycle, protection.involuntary)
    }
    val rumours = InsolvencySource.loadAllArrears().toList.collect {
      case (airlineId, arrears) if names.contains(airlineId) && !protections.get(airlineId).exists(_.isActive) && arrears.exists(_.weeksOverdue(cycle) >= 3) &&
        !history.exists(news => news.source == s"rumour:$airlineId" && news.cycle > cycle - WEEKS_BETWEEN_RUMOURS) => AirlineNews.rumour(airlineId, names(airlineId), cycle)
    }
    val listings = EquityMarketSource.loadAllListings().filter(listing => listing.listingCycle >= lastWeek && names.contains(listing.airlineId))
      .filterNot(listing => history.exists(news => news.source.startsWith(s"listed:${listing.airlineId}:") && news.cycle >= lastWeek))
      .map(listing => AirlineNews.listed(listing.airlineId, names(listing.airlineId), cycle, listing.sharePrice, listing.marketCapitalization))
    val ratings = CreditSource.loadRatingActionsByCycle(cycle).filter(action => names.contains(action.airlineId)).flatMap { action =>
      val previous = action.previous.getOrElse(action.rating)
      val isUpgrade = action.rating.isInvestmentGrade && !previous.isInvestmentGrade
      val notchesDown = action.rating.notch - previous.notch
      val isDowngrade = notchesDown >= 2 || notchesDown > 0 && (previous.isInvestmentGrade && !action.rating.isInvestmentGrade || action.rating == CreditRating.LOWEST)
      val isInCourt = protections.get(action.airlineId).exists(_.isActive) //then a bad rating is no news
      if (isUpgrade) Some(AirlineNews.upgraded(action.airlineId, names(action.airlineId), cycle, action.rating))
      else Option.when(isDowngrade && !isInCourt)(AirlineNews.downgraded(action.airlineId, names(action.airlineId), cycle, previous, action.rating))
    }

    (court ++ rumours ++ listings ++ ratings).filterNot(news => news.source.count(_ == ':') > 1 && reported.contains(news.source))
      .filter(news => news.airlineId.exists(airlineId => isLarge(airlineId, cycle) || protections.get(airlineId).exists(hasBegun(_, history))))
  }

  /** Called before an airline that failed loses everything, as nothing would be left to report on afterwards */
  def reportCollapse(airline: Airline): Unit = {
    val cycle = CycleSource.loadCycle()
    val isKnown = InsolvencySource.loadProtection(airline.id).exists(hasBegun(_, NewsSource.load(cycle - HISTORY_WEEKS, cycle)))
    if (!airline.isGenerated && (isKnown || isLarge(airline.id, cycle))) NewsSource.save(List(AirlineNews.collapsed(airline.id, airline.name, cycle)))
  }

  private def writeFillers(cycle: Int, count: Int, economy: WorldEconomy, history: List[News]): List[News] =
    if (count == 0) Nil
    else {
      //some cities are called "Lille/Lesquin"
      val cities = Random.shuffle(AirportSource.loadAllAirports(false).filter(airport => airport.basePopulation >= MIN_CITY_POPULATION && !COUNTRIES_WITHOUT_JOKES.contains(airport.countryCode)).map(_.city.takeWhile(_ != '/').trim).distinct)
      if (cities.size < 2 * count) Nil
      else {
        val lastUse = history.reverse.map(news => news.source -> news.cycle).toMap
        def write(options: Vector[String], kind: String, category: NewsCategory.Value, index: Int): News = {
          //the ones that have not been used for longest, so that nothing comes back soon
          val candidates = options.sortBy(headline => lastUse.getOrElse(sourceOf(kind, headline), Int.MinValue))
          val headline = candidates(Random.nextInt(Math.max(1, options.size / 5)))
          News(cycle, category, Headlines.fillIn(headline, cities.slice(index * 2, index * 2 + 2)), sourceOf(kind, headline))
        }
        val hasCommentary = Random.nextDouble() < 0.2
        (0 until count).toList.map { index =>
          if (index == 0 && hasCommentary) write(Headlines.commentary(economy), "comment", NewsCategory.ECONOMY, index)
          else write(Headlines.trivia, "trivia", NewsCategory.WORLD, index)
        }.distinctBy(_.source)
      }
    }

  private def sourceOf(kind: String, headline: String): String = s"$kind:${headline.hashCode.toHexString}"
}
