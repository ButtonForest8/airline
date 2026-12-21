package com.patson.model

/**
 * Corporate income tax position of an airline, modeled on US federal rules:
 *  - the tax year is 52 cycles; each week pays the liability on year-to-date taxable income less what was already paid,
 *    so a losing week refunds estimated tax paid earlier in the same year
 *  - a loss for the full year becomes a net operating loss (NOL) that is carried forward indefinitely (no carryback)
 *  - the NOL deduction is limited to 80% of a year's taxable income
 *
 * @param lossCarryforward NOL brought into the current tax year
 */
case class TaxAccount(
  airlineId: Int,
  lossCarryforward: Long = 0L,
  yearTaxableIncome: Long = 0L,
  yearTaxPaid: Long = 0L,
  taxYear: Int = 0,
  rate: BigDecimal = CountryTaxRate.DEFAULT_RATE //set from the headquarters country, not stored
) {
  def lossDeduction: Long = {
    val limit = (BigDecimal(Math.max(0L, yearTaxableIncome)) * TaxAccount.LOSS_DEDUCTION_LIMIT)
      .setScale(0, BigDecimal.RoundingMode.DOWN)
      .toLong
    Math.min(lossCarryforward, limit)
  }

  def yearLiability: Long =
    (BigDecimal(Math.max(0L, yearTaxableIncome) - lossDeduction) * rate)
      .setScale(0, BigDecimal.RoundingMode.HALF_UP)
      .toLong

  /** NOL that would be carried into next year if the tax year ended now */
  def projectedLossCarryforward: Long =
    lossCarryforward - lossDeduction + Math.max(0L, -yearTaxableIncome)

  def rollForwardTo(year: Int): TaxAccount =
    if (year <= taxYear) this
    else TaxAccount(airlineId, lossCarryforward = projectedLossCarryforward, taxYear = year, rate = rate)

  /**
   * Books one week of pre-tax profit.
   *
   * @return the updated account and the tax due for the week (negative for a refund)
   */
  def assess(profitBeforeTax: Long, cycle: Int): (TaxAccount, Long) = {
    val current = rollForwardTo(cycle / TaxAccount.WEEKS_PER_TAX_YEAR)
    val accrued = current.copy(yearTaxableIncome = current.yearTaxableIncome + profitBeforeTax)
    val liability = accrued.yearLiability
    (accrued.copy(yearTaxPaid = liability), liability - current.yearTaxPaid)
  }
}

object TaxAccount {
  val LOSS_DEDUCTION_LIMIT = BigDecimal("0.80")
  val WEEKS_PER_TAX_YEAR = 52
}
