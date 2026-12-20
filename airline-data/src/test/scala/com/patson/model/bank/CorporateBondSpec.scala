package com.patson.model.bank

import org.scalatest.{Matchers, WordSpecLike}

class CorporateBondSpec extends WordSpecLike with Matchers {
  "corporate bond pricing" should {
    "price leverage, profitability, size, requested amount and SOFR into yield" in {
      val healthyMarket = BondMarketSnapshot(
        cycle = 100,
        sofr = BigDecimal(0.045),
        maxIssueAmount = BondMarket.MAX_BOND_AMOUNT,
        outstandingDebt = 100_000_000L,
        assetBase = 2_000_000_000L,
        annualOperatingProfit = 250_000_000L,
        outstandingBondCount = 0
      )
      val healthyOffer = BondMarket.estimateOffer(50_000_000L, 5 * 52, healthyMarket).toOption.get
      val higherSofr = BondMarket.estimateOffer(50_000_000L, 5 * 52, healthyMarket.copy(sofr = BigDecimal(0.06))).toOption.get
      val higherLeverage = BondMarket.estimateOffer(50_000_000L, 5 * 52, healthyMarket.copy(outstandingDebt = 800_000_000L)).toOption.get
      val lowerProfit = BondMarket.estimateOffer(50_000_000L, 5 * 52, healthyMarket.copy(annualOperatingProfit = 0L)).toOption.get
      val smallerCompany = BondMarket.estimateOffer(
        1_250_000L,
        5 * 52,
        healthyMarket.copy(outstandingDebt = 2_500_000L, assetBase = 50_000_000L, annualOperatingProfit = 6_250_000L)
      ).toOption.get
      val largerIssue = BondMarket.estimateOffer(100_000_000L, 5 * 52, healthyMarket).toOption.get

      higherSofr.annualYield should be > healthyOffer.annualYield
      higherLeverage.annualYield should be > healthyOffer.annualYield
      lowerProfit.annualYield should be > healthyOffer.annualYield
      smallerCompany.annualYield should be > healthyOffer.annualYield
      largerIssue.annualYield should be > healthyOffer.annualYield
      healthyOffer.netProceeds shouldBe healthyOffer.principal - healthyOffer.underwritingFee
      healthyOffer.underwritingFee should be > 0L
    }

    "reject invalid terms and issues above the underwritten amount" in {
      val market = BondMarketSnapshot(100, BigDecimal(0.045), 2_000_000L, 0L, 2_000_000L, 0L, 0)
      BondMarket.estimateOffer(1_000_000L, 4 * 52, market).isLeft shouldBe true
      BondMarket.estimateOffer(3_000_000L, 5 * 52, market).isLeft shouldBe true
    }
  }

  "a pending bond" should {
    "settle net of fees, pay weekly coupons, and repay face value at maturity" in {
      val bond = CorporateBond(
        airlineId = 1,
        principal = 1_000_000L,
        annualYield = BigDecimal(0.10),
        issueCycle = 10,
        settlementCycle = 11,
        maturityCycle = 15,
        lastPaymentCycle = 10,
        underwritingFee = 25_000L
      )

      bond.cashFlowsAt(10).netProceeds shouldBe 0L
      val settlement = bond.cashFlowsAt(11)
      settlement.netProceeds shouldBe 975_000L
      settlement.interest shouldBe 0L
      bond.cashFlowsAt(12).interest shouldBe bond.weeklyCoupon

      val maturity = bond.copy(lastPaymentCycle = 12).cashFlowsAt(15)
      maturity.interest shouldBe bond.weeklyCoupon * 3
      maturity.principal shouldBe bond.principal
      maturity.matured shouldBe true

      val rollover = bond.copy(autoRenew = true)
      rollover.cashFlowsAt(15, renewAtMaturity = true).principal shouldBe 0L
      val market = BondMarketSnapshot(15, BigDecimal(0.05), 2_000_000L, 0L, 2_000_000L, 100_000L, 0)
      val offer = BondMarket.estimateOffer(bond.principal, 5 * 52, market).toOption.get
      val renewedBond = rollover.renewedAt(15, offer)
      renewedBond.settlementCycle shouldBe 15
      renewedBond.maturityCycle shouldBe 15 + offer.term
      renewedBond.autoRenew shouldBe true
    }

    "simple bank loans" should {
      "price off simulated SOFR plus the bank spread and term premium" in {
        val options = com.patson.model.Bank.getLoanOptions(1_000_000L, BigDecimal(0.085), 100)

        options.head.annualRate shouldBe BigDecimal(0.085)
        options.last.annualRate shouldBe BigDecimal(0.105)
      }
    }
  }
}
