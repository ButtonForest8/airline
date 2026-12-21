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

  test("income tax is charged on profit and reduces net income and operating cash flow") {
    val (account, tax) = TaxAccount(1).assess(1_000L, cycle = 1)
    assert(tax == 210L)
    assert(account.projectedLossCarryforward == 0L)

    val income = AirlineIncome(1, links = LinksIncome(1, revenue = 1_000L), transactions = TransactionsIncome(1), others = OthersIncome(1), incomeTax = tax)
    assert(income.netIncome == 790L)
    assert(AirlineCashFlow(1, operation = 1_000L, incomeTax = -tax).operatingCashFlow == 790L)
  }

  test("a later loss in the same tax year refunds tax already paid") {
    val (profitable, _) = TaxAccount(1).assess(1_000L, cycle = 1)
    val (partlyReversed, partialRefund) = profitable.assess(-400L, cycle = 2)
    assert(partialRefund == -84L)

    val (lossMaking, fullRefund) = partlyReversed.assess(-1_000L, cycle = 3)
    assert(fullRefund == -126L)
    assert(lossMaking.yearTaxPaid == 0L)
    assert(lossMaking.projectedLossCarryforward == 400L)
  }

  test("a loss year carries forward and offsets at most 80% of later profit") {
    val (lossYear, lossTax) = TaxAccount(1).assess(-1_000L, cycle = 51)
    assert(lossTax == 0L)

    val (nextYear, tax) = lossYear.assess(500L, cycle = 52)
    assert(nextYear.lossCarryforward == 1_000L)
    assert(nextYear.lossDeduction == 400L)
    assert(tax == 21L)
    assert(nextYear.projectedLossCarryforward == 600L)

    val (laterYear, _) = nextYear.assess(0L, cycle = 104)
    assert(laterYear.lossCarryforward == 600L)
    assert(laterYear.yearTaxPaid == 0L)
  }

  test("monthly and yearly statements sum tax and keep the latest loss balance") {
    def week(tax: Long, losses: Long) = AirlineIncome(1, links = LinksIncome(1), transactions = TransactionsIncome(1), others = OthersIncome(1), incomeTax = tax, lossCarryforward = losses)
    val total = week(30L, 500L).update(week(-10L, 200L))
    assert(total.incomeTax == 20L)
    assert(total.lossCarryforward == 200L)
  }

  test("tax rate follows the headquarters country") {
    assert(CountryTaxRate.forCountry("FR") == BigDecimal("0.3613"))
    assert(CountryTaxRate.forCountry("US") == BigDecimal("0.2553"))
    assert(CountryTaxRate.forCountry("KY") == BigDecimal(0))
    assert(CountryTaxRate.forCountry("??") == CountryTaxRate.DEFAULT_RATE)

    val (_, tax) = TaxAccount(1, rate = CountryTaxRate.forCountry("IE")).assess(1_000L, cycle = 1)
    assert(tax == 125L)
  }

  test("balance sheet balances") {
    val sheet = BalanceSheet(1, 10, cash = 100L, aircraft = 900L, hedgeAsset = 20L, currentLoans = 50L, longTermBonds = 400L,
      hedgeLiability = 5L, shareCapital = 200L, treasuryStock = -30L, dividends = -10L)

    assert(sheet.totalAssets == 1_020L)
    assert(sheet.totalLiabilities == 455L)
    assert(sheet.totalEquity == 565L)
    assert(sheet.shareCapital + sheet.treasuryStock + sheet.dividends + sheet.hedgeReserve + sheet.retainedEarnings == sheet.totalEquity)
  }

  test("bond carrying amount accretes from net proceeds to face value") {
    val bond = CorporateBond(1, 100_000_000L, BigDecimal("0.10"), 9, 10, 114, 10, 1_000_000L)

    assert(bond.carryingAmount(10) == 99_000_000L)
    assert(bond.carryingAmount(62) > 99_000_000L && bond.carryingAmount(62) < 100_000_000L)
    assert(bond.carryingAmount(114) == 100_000_000L)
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
    assert(Computation.calculateAirplaneSellValue(airplane) == 40_000_000)
  }
}
