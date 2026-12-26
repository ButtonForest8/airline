package com.patson.model.news

import com.patson.model.bank.{CreditRating, Money}
import com.patson.model.economy._

import scala.io.Source
import scala.util.Random

object NewsCategory extends Enumeration {
  type NewsCategory = Value
  val ECONOMY, OIL, AIRLINES, WORLD = Value
}

/**
 * @param detail what a serious headline means for an airline
 * @param source identifies what the headline is about, so that nothing is reported twice
 * @param airlineId the airline of a player that it is about, if any
 */
case class News(cycle: Int, category: NewsCategory.Value, headline: String, source: String, detail: Option[String] = None, airlineId: Option[Int] = None, id: Int = 0)

/** What the bulletin writes about the economy, oil and airlines */
object Headlines {
  import NewsCategory._

  /** the ones that mean nothing */
  lazy val trivia: Vector[String] = {
    val source = Source.fromInputStream(getClass.getResourceAsStream("/news-headlines.txt"), "UTF-8")
    try source.getLines().map(_.trim).filter(line => line.nonEmpty && !line.startsWith("#")).toVector
    finally source.close()
  }

  def fillIn(headline: String, cities: Seq[String]): String =
    headline.replace("{city2}", cities(1)).replace("{city}", cities.head)

  private def pick(options: String*): String = options(Random.nextInt(options.size))

  def ofPhase(previous: EconomyPhase, economy: WorldEconomy): News = {
    import EconomyPhase._
    val (headline, detail) = economy.phase match {
      case Boom => (pick("World economy is booming, champagne makers cannot keep up", "Factories run day and night as world economy shifts into top gear", "Shops are full, trains are full, wallets are full: the boom is here"),
        "More people fly, and you earn a bit more on every ticket. Interest rates and the oil price tend to rise.")
      case Slowdown => (pick("Economists see dark clouds over the world economy", "Orders are drying up: is the party over?", "World economy loses speed, central bankers lose sleep"),
        "This may pass, or turn into a recession. A good time to check how much cash and debt you have.")
      case Recession => (pick("It is official: the world economy is in recession", "Companies cancel business trips as recession bites", "Recession confirmed, piggy banks sold out"),
        "Fewer people fly, and you earn less on every ticket. Routes that were barely profitable may lose money now. Interest rates usually fall, but lenders ask for a larger margin.")
      case Crisis => (pick("Banking giant Goldfish & Sons collapses, markets in free fall", "Financial crisis: banks stop trusting each other, and then themselves", "Stock markets plunge as credit dries up around the world"),
        "A severe downturn. You earn less on every ticket, share prices suffer and new debt is expensive. Protect your cash.")
      case Recovery => (pick("Green shoots: the economy is growing again", "The worst is over, say economists who did not see it coming", "Shops reopen, suitcases come down from the attic"),
        "Passengers are slowly coming back. Aircraft that you order now will fly in better times.")
      case Growth if previous == Slowdown => (pick("Soft landing! Economy avoids recession after all", "Recession called off, economists return umbrellas"),
        "The slowdown has passed without a recession.")
      case Growth => (pick("World economy is back to normal, experts disagree on what normal is", "Steady growth ahead, says everyone with a graph"),
        "Demand and fares are back at about their normal level, and tend to grow slowly from here.")
    }
    News(economy.cycle, ECONOMY, headline, s"phase:${economy.cycle}", Some(detail))
  }

  def ofShockStart(shock: ActiveShock): News = {
    import EconomyShock._
    val severe = shock.severity > 0.6
    val (category, headline, detail) = shock.kind match {
      case OilShortage => (OIL,
        if (severe) pick("Oil shock! Major pipeline shut down, prices explode", "Tankers stuck at sea as key strait closes: oil price soars")
        else pick("Oil producers cut output, prices climb fast", "Fire at giant refinery sends oil price up"),
        "Fuel will be far more expensive for some months. Fuel swaps that you already have protect you. New ones are priced at what the market expects now.")
      case OilGlut => (OIL,
        pick("Oil producers fall out and open the taps, prices tumble", "Huge oil field found under a car park, prices slide", "Storage tanks are full: nobody knows where to put all the oil"),
        "Fuel is cheap for some months. This can be a good moment to lock in the price with fuel swaps.")
      case HealthScare => (ECONOMY,
        if (severe) pick("New virus spreads: travellers cancel trips around the world", "Health authorities advise against unnecessary travel")
        else pick("Nasty flu goes around the world, travellers stay at home", "Sneezing season: a stubborn virus keeps people off aircraft"),
        "Fewer people fly for some weeks, and it takes discounts to tempt the others. It will pass, so make sure your cash lasts.")
      case TravelFever => (ECONOMY,
        pick("Travel fever! Everyone suddenly wants a holiday", "Hit film about a lost suitcase sends millions to the airport", "Long weekend declared in half the world, suitcases sold out"),
        "More tourists fly for some months, and you earn a bit more on every ticket.")
    }
    News(shock.startCycle, category, headline, s"shock:${shock.startCycle}", Some(detail))
  }

  def ofShockEnd(cycle: Int, shock: ActiveShock): News = {
    import EconomyShock._
    val (category, headline, detail) = shock.kind match {
      case OilShortage => (OIL, pick("Oil is flowing again, prices expected to ease", "Tankers are moving, drivers and pilots relieved"), "The oil price slowly returns to normal.")
      case OilGlut => (OIL, pick("Oil producers make up, the days of cheap oil are over", "Storage tanks are empty again, oil price recovers"), "The oil price slowly returns to normal.")
      case HealthScare => (ECONOMY, pick("Virus is beaten, travellers dust off their passports", "The all-clear is given: the world stops sneezing"), "Passengers return at once.")
      case TravelFever => (ECONOMY, pick("Travel fever cools down, sofas are popular again", "Holiday photos have been shown to everyone: travel boom ends"), "Tourist demand and fares are back at their usual level.")
    }
    News(cycle, category, headline, s"shock-end:$cycle", Some(detail))
  }

  def ofOilPrice(cycle: Int, price: Double, weeksAgo: Double): News =
    if (price > weeksAgo) News(cycle, OIL, f"Oil climbs to $$$price%.0f a barrel, traders blame ${pick("the weather", "each other", "the calendar")}", s"oil:$cycle", Some(f"The price was $$$weeksAgo%.0f a month ago."))
    else News(cycle, OIL, f"Oil slips to $$$price%.0f a barrel, ${pick("airlines cheer quietly", "traders shrug", "nobody claims the credit")}", s"oil:$cycle", Some(f"The price was $$$weeksAgo%.0f a month ago."))

  /** without a level: central banks set a round policy rate, while the game has the market rate (SOFR) that follows from it */
  def ofInterestRate(cycle: Int, isCut: Boolean): News =
    if (isCut) News(cycle, ECONOMY, s"Central banks cut interest rates ${pick("to help the economy", "and hope for the best", "after a long lunch")}", s"rate:$cycle", Some("New loans, bonds and leases become cheaper. Older debt with a high rate may be worth refinancing."))
    else News(cycle, ECONOMY, s"Central banks raise interest rates ${pick("to cool prices", "and take away the punch bowl", "for everyone's own good")}", s"rate:$cycle", Some("New loans, bonds and leases become more expensive. Debt that you already have keeps its rate."))

  /** opinions, which may be wrong */
  def commentary(economy: WorldEconomy): Vector[String] = {
    import EconomyPhase._
    val always = Vector(
      "Analyst predicts oil at $200, as he does every year",
      "Economist asked for a forecast, gives four",
      "Stock market up, or down, depending on the time of day",
      "Survey: 100% of central bankers prefer not to say")
    (economy.phase match {
      case Growth => Vector("Economy grows steadily, newspapers struggle to find a headline", "Unemployment falls, employers start being nice", "Aircraft makers report healthy order books and unhealthy coffee")
      case Boom => Vector("\"This time it is different\", say investors, as they did last time", "Business class is full, executives spotted in row 38", "Property prices in {city} reach the moon, view included", "Taxi driver in {city} gives share tips", "Aircraft makers sell delivery slots for the next decade")
      case Slowdown => Vector("Recession or not? Economists toss a coin, lose it", "Companies in {city} swap business trips for longer emails", "Investors nervous, buy tinned soup", "Economy is only resting, minister insists")
      case Recession => Vector("Business travellers discover the back of the aircraft", "Companies in {city} replace conference with a phone call", "Tinned soup sales in {city} at record high", "Economists explain why nobody could have predicted this", "Parked aircraft fill the desert, lizards enjoy the shade")
      case Crisis => Vector("Banker in {city} seen paying with coins", "Governments promise to do whatever it takes, ask what it takes", "Mattress sales soar as savers leave their banks", "Investors in {city} exchange shares for a goat")
      case Recovery => Vector("Business trips are back, so are lost laptops", "Consumers in {city} buy something they do not need, economists rejoice", "Parked aircraft leave the desert, lizards protest")
    }) ++ always
  }
}

/** News about the airlines of players. The bulletin never invents an airline */
object AirlineNews {
  import NewsCategory._

  def rumour(airlineId: Int, name: String, cycle: Int): News = News(cycle, AIRLINES, s"Rumour: $name is late with its payments", s"rumour:$airlineId",
    Some("Creditors are said to be losing patience. A restructuring may follow."), Some(airlineId))

  def filed(airlineId: Int, name: String, cycle: Int, filedCycle: Int, involuntary: Boolean): News = News(cycle, AIRLINES,
    if (involuntary) s"Creditors take $name to court: airline now under bankruptcy protection" else s"$name files for bankruptcy protection",
    s"filed:$airlineId:$filedCycle", Some("It keeps flying while it negotiates a plan with its creditors."), Some(airlineId))

  def emerged(airlineId: Int, name: String, cycle: Int, filedCycle: Int): News = News(cycle, AIRLINES, s"$name leaves bankruptcy protection after deal with its creditors",
    s"emerged:$airlineId:$filedCycle", None, Some(airlineId))

  def collapsed(airlineId: Int, name: String, cycle: Int): News = News(cycle, AIRLINES, s"$name goes bankrupt, all flights cancelled", s"collapsed:$airlineId:$cycle",
    Some("Its aircraft and bases are sold to pay its creditors."), Some(airlineId))

  def listed(airlineId: Int, name: String, cycle: Int, sharePrice: BigDecimal, marketValue: BigDecimal): News = News(cycle, AIRLINES,
    f"$name goes public at $$${sharePrice.toDouble}%.2f per share", s"listed:$airlineId:$cycle", Some(s"The airline is worth ${Money.short(marketValue.toLong)} on the stock market."), Some(airlineId))

  def upgraded(airlineId: Int, name: String, cycle: Int, rating: CreditRating): News = News(cycle, AIRLINES,
    s"$name is now investment grade: agencies raise its rating to ${rating.label}", s"rated:$airlineId:$cycle", Some("Lenders see little risk that it cannot pay its debts."), Some(airlineId))

  def downgraded(airlineId: Int, name: String, cycle: Int, previous: CreditRating, rating: CreditRating): News = {
    val notches = rating.notch - previous.notch
    val headline = if (notches == 2) s"Double downgrade: agencies cut $name from ${previous.label} to ${rating.label}"
      else if (notches > 2) s"Rating of $name collapses from ${previous.label} to ${rating.label}"
      else s"Agencies cut rating of $name from ${previous.label} to ${rating.label}"
    val detail = if (rating == CreditRating.LOWEST) "Lenders see a high risk that it cannot pay all its debts."
      else if (previous.isInvestmentGrade && !rating.isInvestmentGrade) "It is no longer investment grade, so new debt becomes more expensive."
      else "New debt becomes more expensive for the airline."
    News(cycle, AIRLINES, headline, s"rated:$airlineId:$cycle", Some(detail), Some(airlineId))
  }
}
