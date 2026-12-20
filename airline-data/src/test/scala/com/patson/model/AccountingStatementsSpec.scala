package com.patson.model

import com.patson.model.bank.CorporateBond
import com.patson.model.airplane.{Airplane, Manufacturer, Model}
import org.scalatest.FunSuite

class AccountingStatementsSpec extends FunSuite {
  test("income statement separates operating profit, capital gains, and interest") {
    val income = AirlineIncome(
      airlineId = 1,
      links = LinksIncome(1, revenue = 100L, expense = 40L),
      transactions = TransactionsIncome(
        1,
        capitalGain = 12L,
        createLink = -5L,
        fuelHedgeCost = -7L
      ),
      others = OthersIncome(1, revenue = 5L, expense = 30L, loanInterest = -10L)
    )

    assert(income.operatingRevenue == 105L)
    assert(income.operatingExpense == 72L)
    assert(income.operatingProfit == 33L)
    assert(income.interestExpense == 10L)
    assert(income.profitBeforeTax == 35L)
  }

  test("cash flow statement reconciles operating, investing, and financing activities") {
    val cashFlow = AirlineCashFlow(
      airlineId = 1,
      operation = 100L,
      loanInterest = -5L,
      loanPrincipal = -20L,
      baseConstruction = -50L,
      buyAirplane = -200L,
      sellAirplane = 20L,
      createLink = -10L,
      facilityConstruction = -25L,
      oilContract = -5L,
      assetTransactions = 15L,
      bondFinancing = 100L,
      equityFinancing = 50L,
      loanFinancing = 70L
    )

    assert(cashFlow.operatingCashFlow == 85L)
    assert(cashFlow.investingCashFlow == -240L)
    assert(cashFlow.debtFinancingCashFlow == 145L)
    assert(cashFlow.financingCashFlow == 195L)
    assert(cashFlow.netCashChange == 40L)
  }

  test("bond effective interest amortizes underwriting fees over its term") {
    val bond = CorporateBond(
      airlineId = 1,
      principal = 100_000_000L,
      annualYield = BigDecimal("0.10"),
      issueCycle = 9,
      settlementCycle = 10,
      maturityCycle = 114,
      lastPaymentCycle = 10,
      underwritingFee = 1_000_000L
    )

    val effectiveInterest = bond.effectiveInterestExpense(10, 114)
    val cashCoupons = bond.weeklyCoupon * 104

    assert(effectiveInterest > cashCoupons)
    assert(effectiveInterest < cashCoupons + 2_000_000L)
  }

  test("discounted aircraft use purchase consideration as carrying and depreciation basis") {
    val model = Model(
      name = "Test aircraft",
      capacity = 100,
      fuelBurn = 1,
      speed = 1,
      range = 1,
      price = 100_000_000,
      lifespan = 20,
      constructionTime = 1,
      manufacturer = Manufacturer("Test", "US"),
      runwayRequirement = 1
    )
    val airplane = Airplane(
      model = model,
      owner = Airline("Test airline"),
      constructedCycle = 0,
      purchasedCycle = 0,
      condition = Airplane.MAX_CONDITION,
      depreciationRate = 1_000_000,
      value = model.price,
      purchaseRate = 0.5
    )

    assert(airplane.carryingValue == 50_000_000L)
    assert(airplane.depreciationExpense == 500_000L)
    assert(Computation.calculateAirplaneSellValue(airplane) == 80_000_000)
  }
}
