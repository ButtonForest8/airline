package com.patson.data

import com.patson.model.{AirlineCashFlow, Bank, CountryTaxRate, Period}
import com.patson.model.bank.{EquityMarket, EquityValuation}

object EquityValuationSource {
  val DEFAULT_SIMULATED_SOFR = BigDecimal("0.045")
  val WEEKS_PER_YEAR = 52
  val MINIMUM_WEEKS_FOR_DCF_RUN_RATE = 13

  def load(airlineId: Int, currentCycle: Int): EquityValuation = {
    val airline = AirlineSource.loadAirlineById(airlineId, true)
    val cash = airline.map(_.getBalance()).getOrElse(0L)
    val taxRate = airline.map(CountryTaxRate.forAirline).getOrElse(CountryTaxRate.DEFAULT_RATE)
    val weeklyCashFlows = CashFlowSource.loadCashFlowsByAirline(airlineId)
      .filter(flow => flow.period == Period.WEEKLY && flow.cycle < currentCycle && flow.cycle >= currentCycle - WEEKS_PER_YEAR)
      .sortBy(_.cycle)
    val weeklyOperatingProfits = IncomeSource
      .loadIncomesByAirline(airlineId, currentCycle - WEEKS_PER_YEAR, currentCycle, Period.WEEKLY)
      .map(income => income.cycle -> income.operatingProfit)
      .toMap
    val weeklyFreeCashFlows = weeklyCashFlows.map { flow =>
      freeCashFlow(flow, weeklyOperatingProfits.getOrElse(flow.cycle, 0L), taxRate)
    }
    val annualFreeCashFlow =
      if (weeklyFreeCashFlows.size < MINIMUM_WEEKS_FOR_DCF_RUN_RATE) 0L
      else boundedLong(weeklyFreeCashFlows.foldLeft(BigInt(0))(_ + _) * WEEKS_PER_YEAR / weeklyFreeCashFlows.size)
    val annualOperatingProfit = IncomeSource
      .loadIncomeByAirline(airlineId, currentCycle - 1, Period.WEEKLY)
      .map(income => boundedLong(BigInt(income.operatingProfitBeforeIfrs16) * WEEKS_PER_YEAR))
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
      annualDebtCost = Bank.getAnnualDebtCost(airlineId, currentCycle).getOrElse(BigDecimal(0)),
      taxRate = taxRate,
      equityRiskPremium = WorldEconomySource.loadForCycle(currentCycle).equityRiskPremium
    )
  }

  //lease payments are deducted like any operating cost, which is why lease liabilities are not also counted as debt here
  private def freeCashFlow(flow: AirlineCashFlow, operatingProfit: Long, taxRate: BigDecimal): BigInt = {
    val estimatedTax = (BigDecimal(Math.max(0L, operatingProfit)) * taxRate)
      .setScale(0, BigDecimal.RoundingMode.HALF_UP)
      .toBigInt
    //add back the tax actually paid (which reflects interest and NOLs) before deducting the unlevered estimate
    BigInt(flow.operatingCashFlow) - BigInt(flow.incomeTax) + BigInt(flow.investingCashFlow) + BigInt(flow.leaseCashFlow) - estimatedTax
  }

  private def boundedLong(value: BigInt): Long =
    value.max(BigInt(Long.MinValue)).min(BigInt(Long.MaxValue)).toLong
}
