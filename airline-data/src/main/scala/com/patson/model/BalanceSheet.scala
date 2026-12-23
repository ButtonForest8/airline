package com.patson.model

import com.patson.model.oil.{JetFuelSpot, JetFuelSwapCurve, OilContract}

/**
 * Point-in-time statement of financial position.
 * Buybacks and dividends are stored as negative equity amounts.
 */
case class BalanceSheet(
  airlineId: Int,
  cycle: Int,
  cash: Long = 0L,
  aircraft: Long = 0L,
  bases: Long = 0L,
  lounges: Long = 0L,
  airportAssets: Long = 0L,
  deferredTaxAsset: Long = 0L,
  hedgeAsset: Long = 0L,
  currentLoans: Long = 0L,
  longTermLoans: Long = 0L,
  currentBonds: Long = 0L,
  longTermBonds: Long = 0L,
  hedgeLiability: Long = 0L,
  shareCapital: Long = 0L,
  treasuryStock: Long = 0L,
  dividends: Long = 0L,
  rightOfUseAssets: Long = 0L,
  leaseDeposits: Long = 0L,
  currentLeaseLiabilities: Long = 0L,
  longTermLeaseLiabilities: Long = 0L,
  /** missed payments, and what former lessors and suppliers claim */
  overduePayments: Long = 0L
) {
  def currentAssets: Long = cash
  def nonCurrentAssets: Long = aircraft + bases + lounges + airportAssets + deferredTaxAsset + hedgeAsset + rightOfUseAssets + leaseDeposits
  def totalAssets: Long = currentAssets + nonCurrentAssets
  def currentLiabilities: Long = currentLoans + currentBonds + currentLeaseLiabilities + overduePayments
  def nonCurrentLiabilities: Long = longTermLoans + longTermBonds + hedgeLiability + longTermLeaseLiabilities
  def totalLiabilities: Long = currentLiabilities + nonCurrentLiabilities
  def totalEquity: Long = totalAssets - totalLiabilities
  /** unrealized swap gains and losses, which have not passed through the income statement */
  def hedgeReserve: Long = hedgeAsset - hedgeLiability
  /** what is left of equity: founder capital plus accumulated earnings */
  def retainedEarnings: Long = totalEquity - shareCapital - treasuryStock - dividends - hedgeReserve
  def leaseLiabilities: Long = currentLeaseLiabilities + longTermLeaseLiabilities
  def totalDebt: Long = currentLoans + longTermLoans + currentBonds + longTermBonds + leaseLiabilities + overduePayments
  def netDebt: Long = totalDebt - cash
}

object BalanceSheet {
  /** Mark-to-market of a fuel swap against the quote for its remaining term, undiscounted. Positive is in our favor. */
  def swapFairValue(contract: OilContract, spot: JetFuelSpot, cycle: Int): Long = {
    val remainingWeeks = Math.max(0, contract.endCycle - cycle)
    if (remainingWeeks == 0) 0L
    else Math.round((JetFuelSwapCurve.quotePrice(spot, remainingWeeks) - contract.contractPrice) * contract.volume * remainingWeeks)
  }
}
