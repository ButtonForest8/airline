package com.patson.model.bank

import org.scalatest.FunSuite

class EquityMarketSpec extends FunSuite {
  test("IPO starts with a 20 percent public float after underwriting") {
    val offer = EquityMarket.estimateIpo(EquityValuation(10_000_000L, 40_000_000L, 10_000_000L, 2_000_000L))
    val listing = EquityListing(
      airlineId = 1,
      issuedShares = EquityMarket.FOUNDER_SHARES + offer.shares,
      publicShares = offer.shares,
      sharePrice = offer.pricePerShare,
      listingCycle = 0,
      lastUpdatedCycle = 0
    )

    assert(listing.publicFloatPercent == BigDecimal(20))
    assert(offer.netProceeds == offer.grossProceeds - offer.underwritingFee)
    assert(offer.underwritingFee > 0)
  }

  test("seasoned offering uses an issue-size discount and reprices the post-issue shares") {
    val listing = EquityListing(1, 12_500_000L, 2_500_000L, BigDecimal("4.00"), 0, 0)
    val offer = EquityMarket.estimateSeasonedOffer(100_000_000L, listing).toOption.get
    val postIssuePrice = EquityMarket.priceAfterIssuance(
      listing.sharePrice, listing.issuedShares, offer.netProceeds, offer.shares
    )

    assert(offer.shares == listing.issuedShares)
    assert(offer.discountRate == BigDecimal("0.225"))
    assert(offer.cappedByShareLimit)
    assert(offer.netProceeds < offer.grossProceeds)
    assert(postIssuePrice < listing.sharePrice)

    val smallOffer = EquityMarket.estimateSeasonedOffer(5_000_000L, listing).toOption.get
    val mediumOffer = EquityMarket.estimateSeasonedOffer(25_000_000L, listing).toOption.get
    assert(!smallOffer.cappedByShareLimit)
    assert(smallOffer.discountRate >= EquityMarket.BASE_SEASONED_DISCOUNT)
    assert(mediumOffer.discountRate > smallOffer.discountRate)
    assert(smallOffer.pricePerShare > mediumOffer.pricePerShare)

    val tinyPriceListing = listing.copy(sharePrice = BigDecimal("0.01"))
    val maximumAmountOffer = EquityMarket.estimateSeasonedOffer(Long.MaxValue, tinyPriceListing).toOption.get
    assert(maximumAmountOffer.shares == tinyPriceListing.issuedShares)
  }

  test("dividends are limited by both available cash and recent profitability") {
    val listing = EquityListing(1, 12_500_000L, 2_500_000L, BigDecimal("4.00"), 0, 0)
    val valuation = EquityValuation(10_000_000L, 30_000_000L, 5_000_000L, 2_000_000L)
    val affordable = EquityMarket.estimateDividend(BigDecimal("0.02"), listing, valuation)

    assert(affordable.isRight)
    assert(affordable.toOption.get.totalPayout == 250_000L)
    assert(EquityMarket.estimateDividend(BigDecimal("0.05"), listing, valuation).isLeft)
  }

  test("buybacks cannot exceed cash limits or the cycle's public-float limit") {
    val listing = EquityListing(1, 12_500_000L, 2_500_000L, BigDecimal("4.00"), 0, 0)
    val valuation = EquityValuation(10_000_000L, 30_000_000L, 5_000_000L, 2_000_000L)
    val quote = EquityMarket.estimateBuyback(10_000_000L, listing, valuation).toOption.get

    assert(quote.shares <= listing.publicShares / 10)
    assert(quote.totalCost <= EquityMarket.maximumDistributableCash(valuation))
    assert(EquityMarket.estimateBuyback(10_000_000L, listing.copy(publicShares = 0), valuation).isLeft)
  }

  test("share prices mean-revert toward fundamental value with bounded market shocks") {
    val rising = EquityMarket.nextSharePrice(BigDecimal("10.00"), BigDecimal("20.00"), BigDecimal(0))
    val falling = EquityMarket.nextSharePrice(BigDecimal("20.00"), BigDecimal("10.00"), BigDecimal(0))
    val maximumRise = EquityMarket.nextSharePrice(BigDecimal("10.00"), BigDecimal("100.00"), BigDecimal("1"))

    assert(rising > BigDecimal("10.00"))
    assert(falling < BigDecimal("20.00"))
    assert(maximumRise <= BigDecimal("12.00"))
  }

  test("DCF values equity as enterprise value less debt and responds to simulated SOFR") {
    val lowRate = EquityValuation(
      cash = 0L,
      assets = 0L,
      debt = 20_000_000L,
      annualOperatingProfit = 0L,
      annualFreeCashFlow = 40_000_000L,
      freeCashFlowWeeks = 52,
      riskFreeRate = BigDecimal("0.03"),
      annualDebtCost = BigDecimal("0.05")
    )
    val lowRateValue = EquityMarket.calculateDcfValuation(lowRate)
    val highRateValue = EquityMarket.calculateDcfValuation(lowRate.copy(riskFreeRate = BigDecimal("0.09")))

    assert(lowRateValue.equityValue == lowRateValue.enterpriseValue - BigDecimal(lowRate.debt))
    assert(highRateValue.enterpriseValue < lowRateValue.enterpriseValue)
    assert(highRateValue.wacc > lowRateValue.wacc)
  }

  test("distress costs create an interior airline leverage optimum near two-thirds debt") {
    val riskFreeRate = BigDecimal("0.0475")
    val costOfDebt = BigDecimal("0.0875")
    val target = EquityMarket.estimateOptimalDebtWeight(riskFreeRate, costOfDebt)
    val targetWacc = EquityMarket.estimateWeightedAverageCostOfCapital(target, riskFreeRate, costOfDebt)
    val allEquityWacc = EquityMarket.estimateWeightedAverageCostOfCapital(BigDecimal(0), riskFreeRate, costOfDebt)
    val highDebtWacc = EquityMarket.estimateWeightedAverageCostOfCapital(BigDecimal("0.95"), riskFreeRate, costOfDebt)

    assert(target >= BigDecimal("0.60") && target <= BigDecimal("0.75"))
    assert(targetWacc < allEquityWacc)
    assert(targetWacc < highDebtWacc)
    assert(
      EquityMarket.estimateOptimalDebtWeight(riskFreeRate, BigDecimal("0.15")) < target
    )
  }

  test("pre-operational airline has no artificial minimum enterprise or equity value") {
    val noAssetsOrCash = EquityMarket.calculateDcfValuation(EquityValuation(0L, 0L, 0L, 0L))
    val debtOnly = EquityMarket.calculateDcfValuation(EquityValuation(0L, 0L, 500_000L, 0L))

    assert(noAssetsOrCash.enterpriseValue == BigDecimal(0))
    assert(noAssetsOrCash.equityValue == BigDecimal(0))
    assert(noAssetsOrCash.currentDebtWeight == BigDecimal(0))
    assert(debtOnly.enterpriseValue == BigDecimal(500_000L))
    assert(debtOnly.equityValue == BigDecimal(0))
  }

  private val listed = EquityListing(1, 12_500_000L, 2_500_000L, BigDecimal("4.00"), 0, 0)

  test("founder's wealth counts the founder's own shares and dividends only") {
    val wealth = EquityMarket.founderWealth(listed, BigDecimal("0.50"))
    assert(wealth.stakePercent == BigDecimal(80))
    assert(wealth.sharesValue == BigDecimal(40_000_000L))
    assert(wealth.dividendsReceived == BigDecimal(5_000_000L))
    assert(wealth.total == BigDecimal(45_000_000L))
    assert(EquityMarket.privateFounderWealth(EquityValuation(30_000_000L, 0L, 5_000_000L, 0L)).total == BigDecimal(25_000_000L))
  }

  test("buying out outside shareholders costs the share price for each of their shares") {
    assert(listed.publicValue == 10_000_000L)
  }

  test("issuing shares makes the company bigger but not the founder richer") {
    val offer = EquityMarket.estimateSeasonedOffer(25_000_000L, listed).toOption.get
    val after = listed.copy(
      issuedShares = listed.issuedShares + offer.shares,
      publicShares = listed.publicShares + offer.shares,
      sharePrice = EquityMarket.priceAfterIssuance(listed.sharePrice, listed.issuedShares, offer.netProceeds, offer.shares))
    assert(after.marketCapitalization > listed.marketCapitalization)
    assert(EquityMarket.founderWealth(after, 0).total < EquityMarket.founderWealth(listed, 0).total)
    assert(EquityMarket.founderWealth(after, 0).stakePercent == listed.founderPercentAfterIssuing(offer.shares))
  }

  test("a dividend moves value from the founder's shares to the founder's pocket") {
    val perShare = BigDecimal("0.40")
    val after = listed.copy(sharePrice = EquityMarket.priceAfterDistribution(listed.sharePrice, listed.issuedShares, 5_000_000L))
    assert(EquityMarket.founderWealth(after, perShare).total == EquityMarket.founderWealth(listed, 0).total)
  }

  test("new shares can be sold every 26 weeks") {
    assert(EquityMarket.issueRestriction(10, 10).exists(_.contains("26 weeks")))
    assert(EquityMarket.issueRestriction(10, 35).exists(_.contains("1 week")))
    assert(EquityMarket.issueRestriction(10, 36).isEmpty)
  }

  test("ticker validation accepts one to five letters and normalizes case") {
    assert(EquityMarket.validateTicker("air") == Right("AIR"))
    assert(EquityMarket.validateTicker("A").isRight)
    assert(EquityMarket.validateTicker("AIR123").isLeft)
    assert(EquityMarket.validateTicker("TOOLONG").isLeft)
  }
}
