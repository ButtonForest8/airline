package com.patson.model.economy

import com.patson.model.PassengerType
import com.patson.model.oil.OilPrice

import java.time.LocalDate
import scala.util.Random

/**
 * @param weeks how long a phase lasts
 * @param trend where the activity is heading, in % above or below normal
 * @param speed how much of the way to the trend the activity goes in a week
 */
sealed abstract class EconomyPhase(val label: String, val description: String, val weeks: (Int, Int), val trend: (Double, Double), val speed: Double = 0.05) {
  def isDownturn: Boolean = this == EconomyPhase.Recession || this == EconomyPhase.Crisis
}

object EconomyPhase {
  case object Growth extends EconomyPhase("Growth", "The economy grows at a healthy pace.", (60, 110), (1.5, 4))
  case object Boom extends EconomyPhase("Boom", "Business is booming. Passengers spend more, but borrowing gets expensive too.", (26, 60), (5, 8))
  case object Slowdown extends EconomyPhase("Slowdown", "Growth is fading. This can pass, or become a recession.", (13, 26), (-3, -1))
  case object Recession extends EconomyPhase("Recession", "Companies cut travel budgets, and families look for cheaper tickets.", (26, 44), (-11, -8), 0.07)
  case object Crisis extends EconomyPhase("Financial crisis", "Banks are in trouble, and everyone is saving money. New debt is expensive.", (34, 52), (-16, -13), 0.10)
  case object Recovery extends EconomyPhase("Recovery", "The worst is over, and passengers are coming back.", (26, 45), (-1, 1))

  //lazy, as a phase that is used before this object is ready would be missing from it
  lazy val values: List[EconomyPhase] = List(Growth, Boom, Slowdown, Recession, Crisis, Recovery)
  def byName(name: String): EconomyPhase = values.find(_.toString == name).getOrElse(Growth)

  def next(phase: EconomyPhase, random: Random): EconomyPhase = phase match {
    case Growth => if (random.nextDouble() < 0.65) Boom else Slowdown
    case Boom => Slowdown
    case Slowdown =>
      val chance = random.nextDouble()
      if (chance < 0.30) Growth else if (chance < 0.86) Recession else Crisis
    case Recession | Crisis => Recovery
    case Recovery => Growth
  }
}

/** Something sudden, on top of the slow movement of the economy */
sealed abstract class EconomyShock(val label: String, val description: String, val weeklyChance: Double, val weeks: (Int, Int)) {
  def isBad: Boolean = this == EconomyShock.OilShortage || this == EconomyShock.HealthScare
}

object EconomyShock {
  case object OilShortage extends EconomyShock("Oil shortage", "Too little oil reaches the market, so fuel is far more expensive than normal.", 0.003, (16, 40))
  case object OilGlut extends EconomyShock("Oil glut", "There is more oil than anyone needs, so fuel is cheap.", 0.002, (16, 40))
  case object HealthScare extends EconomyShock("Health scare", "A virus makes people put off their trips.", 0.0025, (10, 20))
  case object TravelFever extends EconomyShock("Travel fever", "Everybody wants to see the world, and is ready to pay for it.", 0.0025, (12, 26))

  lazy val values: List[EconomyShock] = List(OilShortage, OilGlut, HealthScare, TravelFever)
  def byName(name: String): Option[EconomyShock] = values.find(_.toString == name)
}

/** @param severity from 0 (mild) to 1 (severe) */
case class ActiveShock(kind: EconomyShock, severity: Double, startCycle: Int, endCycle: Int)

/** Where the oil price is heading, and how much of the way it goes in a week */
case class OilMarket(targetPrice: Double, reversion: Double) {
  /** what traders expect one week later: that everything slowly returns to normal */
  def fading: OilMarket = OilMarket(
    OilMarket.NORMAL.targetPrice + (targetPrice - OilMarket.NORMAL.targetPrice) * OilMarket.WEEKLY_FADING,
    OilMarket.NORMAL.reversion + (reversion - OilMarket.NORMAL.reversion) * OilMarket.WEEKLY_FADING)
}

object OilMarket {
  val WEEKLY_FADING = 0.96
  val NORMAL: OilMarket = OilMarket(OilPrice.DEFAULT_PRICE, 0.04)
}

/**
 * The state of the world economy in one week. Everything it does to airlines is derived from here.
 *
 * @param phaseEndCycle first week of the next phase
 * @param activity how much people and companies earn and spend, in % above or below normal
 */
case class WorldEconomy(cycle: Int, phase: EconomyPhase, phaseEndCycle: Int, trend: Double, activity: Double, shock: Option[ActiveShock] = None) {
  import EconomyShock._

  val index: Double = 100 + activity

  /** share of the normal number of passengers who want to fly */
  def demandFactor(passengerType: PassengerType.Value): Double = {
    val economy = 1 + activity / 100 * (if (passengerType == PassengerType.BUSINESS) 1.4 else 1.0)
    val shockEffect = shock match {
      case Some(ActiveShock(HealthScare, severity, _, _)) => 1 - (0.12 + 0.12 * severity)
      case Some(ActiveShock(TravelFever, severity, _, _)) if passengerType == PassengerType.TOURIST => 1 + 0.08 + 0.07 * severity
      case _ => 1.0
    }
    economy * shockEffect * Season.factor(cycle, passengerType)
  }

  /**
   * What passengers pay on average, compared to the prices that airlines set. In bad times airlines fill their seats with
   * discounts, and in good times the cheapest tickets are gone soon. This hits airlines even if all their flights are full
   */
  val fareLevel: Double = {
    val shockEffect = shock match {
      case Some(ActiveShock(HealthScare, severity, _, _)) => -(0.02 + 0.03 * severity)
      case Some(ActiveShock(TravelFever, severity, _, _)) => 0.01 + 0.02 * severity
      case _ => 0.0
    }
    1 + activity / 100 * 0.45 + shockEffect
  }

  val oilMarket: OilMarket = {
    val price = OilPrice.DEFAULT_PRICE * (1 + activity / 100)
    shock match {
      case Some(ActiveShock(OilShortage, severity, _, _)) => OilMarket(price * (1.45 + 0.35 * severity), 0.12)
      case Some(ActiveShock(OilGlut, severity, _, _)) => OilMarket(price * (0.70 - 0.10 * severity), 0.12)
      case _ => OilMarket(price, OilMarket.NORMAL.reversion)
    }
  }

  /** the rate that central banks are aiming at: low to help a weak economy, high against inflation */
  val interestRateTarget: BigDecimal = {
    val inflation = if (shock.exists(_.kind == OilShortage)) 0.01 else 0.0
    BigDecimal(0.045 + activity * 0.0025 + inflation).max(BigDecimal("0.005")).min(BigDecimal("0.09"))
  }

  /** extra yield that lenders want from every airline in bad times */
  val creditStress: BigDecimal =
    BigDecimal(Math.max(0, -activity) * 0.0008 + (if (phase == EconomyPhase.Crisis) 0.01 else 0.0)).setScale(4, BigDecimal.RoundingMode.HALF_UP)

  /** 6% in normal times */
  val equityRiskPremium: BigDecimal =
    BigDecimal(0.06 - activity * 0.003).max(BigDecimal("0.05")).min(BigDecimal("0.11")).setScale(4, BigDecimal.RoundingMode.HALF_UP)

  def next(random: Random = Random): WorldEconomy = {
    val nextCycle = cycle + 1
    val (nextPhase, nextPhaseEnd, nextTrend) =
      if (nextCycle < phaseEndCycle) (phase, phaseEndCycle, trend)
      else {
        val newPhase = EconomyPhase.next(phase, random)
        (newPhase, nextCycle + WorldEconomy.between(newPhase.weeks, random), newPhase.trend._1 + random.nextDouble() * (newPhase.trend._2 - newPhase.trend._1))
      }
    val nextActivity = activity + (nextTrend - activity) * nextPhase.speed + random.nextGaussian() * WorldEconomy.WEEKLY_NOISE
    copy(cycle = nextCycle, phase = nextPhase, phaseEndCycle = nextPhaseEnd, trend = nextTrend,
      activity = nextActivity.max(-25).min(12), shock = nextShock(nextCycle, nextPhase, random))
  }

  private def nextShock(nextCycle: Int, nextPhase: EconomyPhase, random: Random): Option[ActiveShock] = shock match {
    case Some(active) if nextCycle < active.endCycle => shock
    case Some(_) => None //never one right after the other
    case None if nextCycle < WorldEconomy.FIRST_SHOCK_CYCLE => None
    case None =>
      EconomyShock.values.find(kind => random.nextDouble() < kind.weeklyChance)
        .filterNot(_.isBad && nextPhase.isDownturn) //one disaster at a time, so that a reasonable cash buffer is enough
        .map { kind =>
        ActiveShock(kind, random.nextDouble(), nextCycle, nextCycle + WorldEconomy.between(kind.weeks, random))
      }
  }
}

object WorldEconomy {
  val WEEKLY_NOISE = 0.25
  /** a new world gets half a year without surprises */
  val FIRST_SHOCK_CYCLE = 26

  private def between(range: (Int, Int), random: Random): Int = range._1 + random.nextInt(range._2 - range._1 + 1)

  /** nothing special. Every world starts like this, so that nobody has to found an airline in a crisis */
  def start(cycle: Int): WorldEconomy = WorldEconomy(cycle, EconomyPhase.Growth, cycle + 90, trend = 2.5, activity = 0)
}

/** Mild on purpose: nobody should have to wait for summer to run an airline. Every type of passenger averages out over a year */
object Season {
  //in %, from January to December
  private val TOURIST = Vector(-3, -3, -1, 0, 0, 2, 4, 4, 0, -1, -3, 1)
  private val BUSINESS = Vector(-1, 1, 2, 1, 1, 1, -3, -3, 2, 2, 1, -4)

  /** the same calendar as the date that players see */
  def month(cycle: Int): Int = LocalDate.ofEpochDay(cycle * 7L).getMonthValue

  def factor(cycle: Int, passengerType: PassengerType.Value): Double =
    1 + (if (passengerType == PassengerType.BUSINESS) BUSINESS else TOURIST)(month(cycle) - 1) / 100.0
}
