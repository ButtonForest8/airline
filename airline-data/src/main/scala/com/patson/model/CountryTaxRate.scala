package com.patson.model

import com.patson.model.bank.EquityMarket

import java.util.Locale
import scala.io.Source
import scala.util.Try

/** Corporate tax rate by country of headquarters. Data: Tax Foundation (resources/corporate-tax-rates.csv) */
object CountryTaxRate {
  /** Used for airlines without a headquarters and for countries missing from the data */
  val DEFAULT_RATE: BigDecimal = EquityMarket.SIMULATED_CORPORATE_TAX_RATE

  private lazy val ratesByIso3: Map[String, BigDecimal] = {
    val source = Source.fromInputStream(getClass.getResourceAsStream("/corporate-tax-rates.csv"), "UTF-8")
    try {
      source.getLines().drop(1).flatMap { line =>
        //country names can contain commas, so only rely on the first and last columns
        val columns = line.split(",")
        Try(columns.head.trim -> BigDecimal(columns.last.trim) / 100).toOption
      }.toMap
    } finally {
      source.close()
    }
  }

  /** @param countryCode ISO 3166 alpha-2, as used by the game */
  def forCountry(countryCode: String): BigDecimal = {
    val iso3 =
      if (countryCode == "XK") Some("XKX") //Kosovo has no official ISO code
      else Try(new Locale("", countryCode).getISO3Country).toOption
    iso3.flatMap(ratesByIso3.get).getOrElse(DEFAULT_RATE)
  }

  def forAirline(airline: Airline): BigDecimal =
    airline.getHeadQuarter().map(headquarters => forCountry(headquarters.countryCode)).getOrElse(DEFAULT_RATE)
}
