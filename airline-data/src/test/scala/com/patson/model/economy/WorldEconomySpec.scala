package com.patson.model.economy

import com.patson.model.PassengerType
import com.patson.model.bank.CreditRating
import com.patson.model.news.{AirlineNews, Headlines}
import org.scalatest.{Matchers, WordSpecLike}

import scala.util.Random

class WorldEconomySpec extends WordSpecLike with Matchers {
  private val YEARS = 10
  private def world(seed: Int): Vector[WorldEconomy] = {
    val random = new Random(seed)
    Iterator.iterate(WorldEconomy.start(0))(_.next(random)).take(52 * YEARS).toVector
  }
  private lazy val worlds = (1 to 300).map(world)
  private def starts(world: Vector[WorldEconomy])(condition: WorldEconomy => Boolean) =
    world.zip(world.tail).count { case (before, after) => !condition(before) && condition(after) }

  "The world economy" should {
    "start normally and leave new worlds alone for a while" in {
      val start = WorldEconomy.start(0)
      start.fareLevel shouldBe 1.0
      start.oilMarket shouldBe OilMarket.NORMAL
      start.creditStress shouldBe BigDecimal(0)
      start.equityRiskPremium shouldBe BigDecimal("0.06")
      worlds.foreach { world =>
        world.take(52).exists(_.phase.isDownturn) shouldBe false
        world.take(WorldEconomy.FIRST_SHOCK_CYCLE).exists(_.shock.isDefined) shouldBe false
      }
    }

    "have a recession about every five years and surprises only occasionally" in {
      worlds.map(starts(_)(_.phase.isDownturn)).sum.toDouble / worlds.size shouldBe 1.9 +- 0.4
      worlds.map(starts(_)(_.phase == EconomyPhase.Crisis)).sum.toDouble / worlds.size shouldBe 0.35 +- 0.2
      worlds.foreach(starts(_)(economy => economy.phase.isDownturn && economy.shock.exists(shock => shock.kind.isBad && shock.startCycle == economy.cycle)) shouldBe 0)
      worlds.map(starts(_)(_.shock.isDefined)).sum.toDouble / worlds.size shouldBe 4.2 +- 1.0
    }

    "be normal on average, without ever getting out of hand" in {
      val weeks = worlds.flatten
      weeks.map(_.activity).sum / weeks.size shouldBe 0.0 +- 1.0
      weeks.foreach { economy =>
        economy.fareLevel should (be > 0.85 and be < 1.10)
        PassengerType.values.foreach(economy.demandFactor(_) should (be > 0.45 and be < 1.4))
        economy.interestRateTarget should (be >= BigDecimal("0.005") and be <= BigDecimal("0.09"))
        economy.creditStress should be <= BigDecimal("0.03")
      }
    }

    "hurt airlines in bad times" in {
      val normal = WorldEconomy.start(100)
      val recession = normal.copy(phase = EconomyPhase.Recession, activity = -10)
      recession.fareLevel shouldBe 0.955 +- 0.001
      recession.demandFactor(PassengerType.BUSINESS) should be < recession.demandFactor(PassengerType.TOURIST)
      recession.interestRateTarget should be < normal.interestRateTarget
      recession.creditStress should be > BigDecimal("0.007")
      recession.equityRiskPremium should be > normal.equityRiskPremium
      recession.oilMarket.targetPrice should be < normal.oilMarket.targetPrice
    }
  }

  "The seasons" should {
    "be mild and average out over a year" in {
      PassengerType.values.foreach { passengerType =>
        val factors = (0 until 5218).map(Season.factor(_, passengerType)) //100 years
        factors.min should be >= 0.96
        factors.max should be <= 1.04
        factors.sum / factors.size shouldBe 1.0 +- 0.002
      }
    }
    "follow the calendar that players see" in {
      Season.month(0) shouldBe 1
      Season.month(26) shouldBe 7
    }
  }

  "Headlines" should {
    "leave no gaps and fit into the bulletin" in {
      val economies = EconomyPhase.values.map(phase => WorldEconomy.start(1).copy(phase = phase))
      val texts = Headlines.trivia ++ economies.flatMap(Headlines.commentary)
      texts.map(Headlines.fillIn(_, List("Oslo", "London"))).foreach { text =>
        text should not include "{"
        text.length should be <= 512
      }
      Headlines.trivia.size should be > 100
      Headlines.trivia.distinct.size shouldBe Headlines.trivia.size
      for (phase <- EconomyPhase.values; economy <- economies) Headlines.ofPhase(phase, economy).detail shouldBe defined
      EconomyShock.values.foreach { kind =>
        List(0.0, 1.0).foreach(severity => Headlines.ofShockStart(ActiveShock(kind, severity, 5, 20)).cycle shouldBe 5)
        Headlines.ofShockEnd(20, ActiveShock(kind, 0, 5, 20)).cycle shouldBe 20
      }
    }
    "not name an interest rate, as central banks do not set the one in the game" in {
      List(true, false).foreach(isCut => Headlines.ofInterestRate(5, isCut).headline should not include "%")
    }
    "explain how bad a downgrade is" in {
      def cut(from: String, to: String) = AirlineNews.downgraded(1, "Test Air", 5, CreditRating(from), CreditRating(to))
      cut("B", "CCC").headline shouldBe "Double downgrade: agencies cut Test Air from B to CCC"
      cut("BB", "CCC").headline should include("collapses from BB to CCC")
      cut("BBB-", "BB+").detail.get should include("no longer investment grade")
      cut("B-", "CCC").detail.get should include("high risk")
    }
  }
}
