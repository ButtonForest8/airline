package com.patson.data

import com.patson.model.{AirlineCashFlow, Bank, Period}
import com.patson.model.bank.EquityValuation

object EquityValuationSource {
  val DEFAULT_SIMULATED_SOFR = BigDecimal("0.045")
  val WEEKS_PER_YEAR = 52
  val MINIMUM_WEEKS_FOR_DCF_RUN_RATE = 13

  def load(airlineId: Int, currentCycle: Int): EquityValuation = {
    val cash = AirlineSource.loadAirlineById(airlineId, false).map(_.getBalance()).getOrElse(0L)
    val weeklyCashFlows = CashFlowSource.loadCashFlowsByAirline(airlineId)
      .filter(flow => flow.period == Period.WEEKLY && flow.cycle < currentCycle && flow.cycle >= currentCycle - WEEKS_PER_YEAR)
      .sortBy(_.cycle)
    val weeklyFreeCashFlows = weeklyCashFlows.map(freeCashFlow)
    val annualFreeCashFlow =
      if (weeklyFreeCashFlows.size < MINIMUM_WEEKS_FOR_DCF_RUN_RATE) 0L
      else boundedLong(weeklyFreeCashFlows.foldLeft(BigInt(0))(_ + _) * WEEKS_PER_YEAR / weeklyFreeCashFlows.size)
    val annualOperatingProfit = IncomeSource
      .loadIncomeByAirline(airlineId, currentCycle - 1, Period.WEEKLY)
      .map(income => boundedLong(BigInt(income.profit) * WEEKS_PER_YEAR))
      .getOrElse(0L)
    val riskFreeRate = BankSource.loadLoanInterestRatesFromCycle(0)
      .filter(_.cycle <= currentCycle)
      .sortBy(_.cycle)
      .lastOption
      .map(_.annualRate)
      .getOrElse(DEFAULT_SIMULATED_SOFR)

    EquityValuation(
      cash = cash,
      assets = Bank.getAssets(airlineId),
      debt = Bank.getOutstandingDebt(airlineId, currentCycle),
      annualOperatingProfit = annualOperatingProfit,
      annualFreeCashFlow = annualFreeCashFlow,
      freeCashFlowWeeks = weeklyFreeCashFlows.size,
      riskFreeRate = riskFreeRate,
      annualDebtCost = Bank.getAnnualDebtCost(airlineId, currentCycle).getOrElse(BigDecimal(0))
    )
  }

  private def freeCashFlow(flow: AirlineCashFlow): BigInt =
    BigInt(flow.operation) +
      BigInt(flow.baseConstruction) +
      BigInt(flow.buyAirplane) +
      BigInt(flow.sellAirplane) +
      BigInt(flow.createLink) +
      BigInt(flow.facilityConstruction) +
      BigInt(flow.oilContract) +
      BigInt(flow.assetTransactions)

  private def boundedLong(value: BigInt): Long =
    value.max(BigInt(Long.MinValue)).min(BigInt(Long.MaxValue)).toLong
}
