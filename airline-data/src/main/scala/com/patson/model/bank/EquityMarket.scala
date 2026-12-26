package com.patson.model.bank

case class EquityListing(
  airlineId: Int,
  issuedShares: Long,
  publicShares: Long,
  sharePrice: BigDecimal,
  listingCycle: Int,
  lastUpdatedCycle: Int,
  ticker: Option[String] = None
) {
  def marketCapitalization: BigDecimal = sharePrice * BigDecimal(issuedShares)
  def publicFloatPercent: BigDecimal =
    if (issuedShares <= 0) BigDecimal(0)
    else BigDecimal(publicShares) * 100 / BigDecimal(issuedShares)

  /** what buying out all outside shareholders costs */
  def publicValue: Long = (sharePrice * BigDecimal(publicShares)).setScale(0, BigDecimal.RoundingMode.CEILING).toLong

  /** the founder never sells, so only new shares and buybacks change the size of the stake */
  def founderShares: Long = issuedShares - publicShares
  def founderPercentAfterIssuing(newShares: Long): BigDecimal =
    BigDecimal(founderShares) * 100 / BigDecimal(issuedShares + newShares)
}

/** What the airline has made the player personally: the measure by which selling shares has a price */
case class FounderWealth(stakePercent: BigDecimal, sharesValue: BigDecimal, dividendsReceived: BigDecimal) {
  def total: BigDecimal = sharesValue + dividendsReceived
}

case class EquityValuation(
  cash: Long,
  assets: Long,
  debt: Long,
  annualOperatingProfit: Long,
  annualFreeCashFlow: Long = 0L,
  freeCashFlowWeeks: Int = 0,
  riskFreeRate: BigDecimal = BigDecimal("0.045"),
  annualDebtCost: BigDecimal = BigDecimal(0),
  taxRate: BigDecimal = EquityMarket.SIMULATED_CORPORATE_TAX_RATE,
  /** what investors want for the risk of holding shares: more in bad times */
  equityRiskPremium: BigDecimal = EquityMarket.EQUITY_RISK_PREMIUM
) {
  def bookEquity: Long =
    (BigDecimal(cash) + BigDecimal(assets) - BigDecimal(debt))
      .max(BigDecimal(0))
      .min(BigDecimal(Long.MaxValue))
      .toLong
}

case class DcfValuation(
  enterpriseValue: BigDecimal,
  equityValue: BigDecimal,
  wacc: BigDecimal,
  costOfEquity: BigDecimal,
  costOfDebt: BigDecimal,
  currentDebtWeight: BigDecimal = BigDecimal(0),
  optimalDebtWeight: BigDecimal = BigDecimal("0.65"),
  expectedDistressCost: BigDecimal = BigDecimal(0)
)

case class EquityOffer(
  shares: Long,
  pricePerShare: BigDecimal,
  grossProceeds: Long,
  underwritingFee: Long,
  netProceeds: Long,
  discountRate: BigDecimal = BigDecimal(0),
  cappedByShareLimit: Boolean = false
)

case class DividendQuote(perShare: BigDecimal, shares: Long, totalPayout: Long, maximumPayout: Long)

case class BuybackQuote(
  shares: Long,
  pricePerShare: BigDecimal,
  totalCost: Long,
  maximumShares: Long,
  maximumCost: Long
)

case class EquityHistoryEntry(
  cycle: Int,
  issuedShares: Long,
  publicShares: Long,
  sharePrice: BigDecimal,
  marketCapitalization: BigDecimal,
  bookEquity: Long,
  debt: Long,
  annualOperatingProfit: Long,
  enterpriseValue: BigDecimal = BigDecimal(0),
  annualFreeCashFlow: Long = 0L,
  freeCashFlowWeeks: Int = 0,
  wacc: BigDecimal = BigDecimal(0),
  costOfEquity: BigDecimal = BigDecimal(0),
  costOfDebt: BigDecimal = BigDecimal(0),
  riskFreeRate: BigDecimal = BigDecimal(0)
)

case class EquityAction(
  airlineId: Int,
  cycle: Int,
  actionType: String,
  shares: Long,
  pricePerShare: BigDecimal,
  grossAmount: Long,
  fee: Long,
  cashAmount: Long,
  perShareAmount: BigDecimal = BigDecimal(0)
)

object EquityMarket {
  val FOUNDER_SHARES = 10_000_000L
  val IPO_SHARES = 2_500_000L
  val MAX_SEASONED_SHARES_PER_OFFER = BigDecimal(1)
  val IPO_FEE_RATE = BigDecimal("0.05")
  val SEASONED_FEE_RATE = BigDecimal("0.025")
  val BASE_SEASONED_DISCOUNT = BigDecimal("0.025")
  val SEASONED_SIZE_DISCOUNT = BigDecimal("0.20")
  val MAX_SEASONED_DISCOUNT = BigDecimal("0.40")
  /** counted from the IPO as well as from later issues */
  val WEEKS_BETWEEN_SHARE_ISSUES = 26
  val BUYBACK_PREMIUM = BigDecimal("0.05")
  val MINIMUM_SHARE_PRICE = BigDecimal("0.01")
  val MINIMUM_CASH_RESERVE = 500_000L
  val DEFAULT_DEBT_SPREAD = BigDecimal("0.025")
  val EQUITY_RISK_PREMIUM = BigDecimal("0.06")
  val LONG_RUN_GROWTH_RATE = BigDecimal("0.02")
  val SIMULATED_CORPORATE_TAX_RATE = BigDecimal("0.21")
  val LEVERAGE_EQUITY_PREMIUM = BigDecimal("0.025")
  val DISTRESS_COST_COEFFICIENT = BigDecimal("0.000375")
  val MAX_MODELED_DEBT_WEIGHT = BigDecimal("0.95")

  def calculateDcfValuation(valuation: EquityValuation): DcfValuation = {
    val riskFreeRate = valuation.riskFreeRate.max(BigDecimal(0)).min(BigDecimal("0.50"))
    val costOfDebt =
      if (valuation.annualDebtCost > 0) valuation.annualDebtCost.max(BigDecimal(0)).min(BigDecimal("0.50"))
      else riskFreeRate + DEFAULT_DEBT_SPREAD
    val optimalDebtWeight = estimateOptimalDebtWeight(riskFreeRate, costOfDebt, valuation.taxRate, valuation.equityRiskPremium)
    var currentDebtWeight = BigDecimal(0)
    var costOfEquity = riskFreeRate + valuation.equityRiskPremium
    var distressCost = BigDecimal(0)
    val assetValue = BigDecimal(Math.max(0L, valuation.cash)) + BigDecimal(Math.max(0L, valuation.assets))
    val minimumEnterpriseValue = BigDecimal(Math.max(0L, valuation.debt))
    val annualFreeCashFlow = BigDecimal(Math.max(0L, valuation.annualFreeCashFlow))
    var equityEstimate = BigDecimal(valuation.bookEquity).max(BigDecimal(0))
    var currentWacc = estimateWeightedAverageCostOfCapital(BigDecimal(0), riskFreeRate, costOfDebt, valuation.taxRate, valuation.equityRiskPremium)
    var enterpriseValue = minimumEnterpriseValue.max(assetValue)

    (0 until 5).foreach { _ =>
      val totalCapital = equityEstimate + BigDecimal(Math.max(0L, valuation.debt))
      val rawDebtWeight =
        if (totalCapital <= 0) BigDecimal(0)
        else BigDecimal(Math.max(0L, valuation.debt)) / totalCapital
      currentDebtWeight = rawDebtWeight.max(BigDecimal(0)).min(MAX_MODELED_DEBT_WEIGHT)
      val equityWeight = BigDecimal(1) - currentDebtWeight
      val debtToEquity = currentDebtWeight / equityWeight
      costOfEquity = (riskFreeRate + valuation.equityRiskPremium + LEVERAGE_EQUITY_PREMIUM * debtToEquity)
        .max(BigDecimal("0.06"))
        .min(BigDecimal("0.60"))
      distressCost = expectedDistressCostAtDebtWeight(currentDebtWeight)
      currentWacc = estimateWeightedAverageCostOfCapital(currentDebtWeight, riskFreeRate, costOfDebt, valuation.taxRate, valuation.equityRiskPremium)
        .max(LONG_RUN_GROWTH_RATE + BigDecimal("0.01"))
        .min(BigDecimal("0.50"))
      val dcfEnterpriseValue =
        if (annualFreeCashFlow <= 0) BigDecimal(0)
        else annualFreeCashFlow * (BigDecimal(1) + LONG_RUN_GROWTH_RATE) /
          (currentWacc - LONG_RUN_GROWTH_RATE)
      enterpriseValue = dcfEnterpriseValue.max(assetValue).max(minimumEnterpriseValue)
      equityEstimate = (enterpriseValue - BigDecimal(Math.max(0L, valuation.debt))).max(BigDecimal(0))
    }

    DcfValuation(
      enterpriseValue = enterpriseValue,
      equityValue = enterpriseValue - BigDecimal(Math.max(0L, valuation.debt)),
      wacc = currentWacc,
      costOfEquity = costOfEquity,
      costOfDebt = costOfDebt,
      currentDebtWeight = currentDebtWeight,
      optimalDebtWeight = optimalDebtWeight,
      expectedDistressCost = distressCost
    )
  }

  def estimateOptimalDebtWeight(
    riskFreeRate: BigDecimal,
    costOfDebt: BigDecimal,
    taxRate: BigDecimal = SIMULATED_CORPORATE_TAX_RATE,
    equityRiskPremium: BigDecimal = EQUITY_RISK_PREMIUM
  ): BigDecimal =
    (0 to 95).map { percentage =>
      BigDecimal(percentage) / 100
    }.minBy(weight => estimateWeightedAverageCostOfCapital(weight, riskFreeRate, costOfDebt, taxRate, equityRiskPremium))

  def estimateWeightedAverageCostOfCapital(
    debtWeight: BigDecimal,
    riskFreeRate: BigDecimal,
    costOfDebt: BigDecimal,
    taxRate: BigDecimal = SIMULATED_CORPORATE_TAX_RATE,
    equityRiskPremium: BigDecimal = EQUITY_RISK_PREMIUM
  ): BigDecimal = {
    val boundedDebtWeight = debtWeight.max(BigDecimal(0)).min(MAX_MODELED_DEBT_WEIGHT)
    val equityWeight = BigDecimal(1) - boundedDebtWeight
    val debtToEquity = boundedDebtWeight / equityWeight
    val costOfEquity = (riskFreeRate + equityRiskPremium + LEVERAGE_EQUITY_PREMIUM * debtToEquity)
      .max(BigDecimal("0.06"))
      .min(BigDecimal("0.60"))
    val afterTaxCostOfDebt = costOfDebt * (BigDecimal(1) - taxRate)
    val distressCost = expectedDistressCostAtDebtWeight(boundedDebtWeight)
    equityWeight * costOfEquity + boundedDebtWeight * afterTaxCostOfDebt + distressCost
  }

  def expectedDistressCostAtDebtWeight(debtWeight: BigDecimal): BigDecimal = {
    val boundedDebtWeight = debtWeight.max(BigDecimal(0)).min(MAX_MODELED_DEBT_WEIGHT)
    val equityWeight = BigDecimal(1) - boundedDebtWeight
    val debtToEquity = boundedDebtWeight / equityWeight
    (DISTRESS_COST_COEFFICIENT * debtToEquity * debtToEquity).min(BigDecimal("0.50"))
  }

  def fairEquityValue(valuation: EquityValuation): BigDecimal = calculateDcfValuation(valuation).equityValue

  /** @param dividendsPerShare everything paid on one share since the IPO */
  def founderWealth(listing: EquityListing, dividendsPerShare: BigDecimal): FounderWealth = FounderWealth(
    stakePercent = BigDecimal(100) - listing.publicFloatPercent,
    sharesValue = listing.sharePrice * listing.founderShares,
    dividendsReceived = dividendsPerShare * listing.founderShares
  )

  /** before an IPO the founder owns everything, at its estimated value */
  def privateFounderWealth(valuation: EquityValuation): FounderWealth =
    FounderWealth(BigDecimal(100), fairEquityValue(valuation), BigDecimal(0))

  def issueRestriction(lastIssueCycle: Int, currentCycle: Int): Option[String] = {
    val weeks = lastIssueCycle + WEEKS_BETWEEN_SHARE_ISSUES - currentCycle
    Option.when(weeks > 0)(s"Investors will buy new shares again in $weeks ${if (weeks == 1) "week" else "weeks"}")
  }

  def validateTicker(ticker: String): Either[String, String] = {
    val normalized = ticker.trim.toUpperCase(java.util.Locale.ROOT)
    if (normalized.matches("[A-Z]{1,5}")) Right(normalized)
    else Left("Choose a ticker containing 1 to 5 letters")
  }

  def estimateIpo(valuation: EquityValuation): EquityOffer = {
    val price = (fairEquityValue(valuation) / BigDecimal(FOUNDER_SHARES))
      .max(MINIMUM_SHARE_PRICE)
      .setScale(2, BigDecimal.RoundingMode.HALF_UP)
    val gross = (price * BigDecimal(IPO_SHARES)).setScale(0, BigDecimal.RoundingMode.DOWN).toLong
    val fee = (BigDecimal(gross) * IPO_FEE_RATE).setScale(0, BigDecimal.RoundingMode.CEILING).toLong
    EquityOffer(IPO_SHARES, price, gross, fee, gross - fee)
  }

  def estimateSeasonedOffer(requestedAmount: Long, listing: EquityListing): Either[String, EquityOffer] = {
    if (requestedAmount <= 0) {
      Left("Enter a positive amount to raise")
    } else if (listing.sharePrice <= 0) {
      Left("A valid share price is required before issuing shares")
    } else {
      val shareLimit = (BigDecimal(listing.issuedShares) * MAX_SEASONED_SHARES_PER_OFFER)
        .setScale(0, BigDecimal.RoundingMode.DOWN)
        .toBigInt
        .min(BigInt(Long.MaxValue) - BigInt(listing.issuedShares))
        .max(BigInt(0))
        .toLong
      val marketCapitalization = listing.marketCapitalization.max(BigDecimal(1))
      val maximumRaiseAtMarketPrice = listing.sharePrice * BigDecimal(shareLimit)
      val issueSizeRatio = (BigDecimal(requestedAmount).min(maximumRaiseAtMarketPrice) / marketCapitalization)
        .max(BigDecimal(0))
        .min(BigDecimal(1))
      val calculatedDiscount = (BASE_SEASONED_DISCOUNT + SEASONED_SIZE_DISCOUNT * issueSizeRatio * issueSizeRatio)
        .min(MAX_SEASONED_DISCOUNT)
      val offerPrice = (listing.sharePrice * (BigDecimal(1) - calculatedDiscount))
        .max(MINIMUM_SHARE_PRICE)
        .setScale(2, BigDecimal.RoundingMode.HALF_UP)
      val actualDiscount = BigDecimal(1) - offerPrice / listing.sharePrice
      val requestedShares = ((BigDecimal(requestedAmount) / offerPrice)
        .setScale(0, BigDecimal.RoundingMode.DOWN)
        .min(BigDecimal(shareLimit))).toLong
      val shares = requestedShares
      if (shares <= 0) {
        Left(if (shareLimit <= 0) "The share count limit has been reached" else "The requested amount is too small to issue one share")
      } else {
        val gross = (offerPrice * BigDecimal(shares))
          .setScale(0, BigDecimal.RoundingMode.DOWN)
          .min(BigDecimal(Long.MaxValue))
          .toLong
        val fee = (BigDecimal(gross) * SEASONED_FEE_RATE).setScale(0, BigDecimal.RoundingMode.CEILING).toLong
        Right(EquityOffer(
          shares,
          offerPrice,
          gross,
          fee,
          gross - fee,
          actualDiscount,
          cappedByShareLimit = shares == shareLimit && BigDecimal(gross) < BigDecimal(requestedAmount)
        ))
      }
    }
  }

  def maximumDistributableCash(valuation: EquityValuation): Long = {
    val positiveCash = Math.max(0L, valuation.cash)
    val reserve = Math.max(MINIMUM_CASH_RESERVE, positiveCash / 10)
    val cashAvailable = (BigInt(positiveCash) - BigInt(reserve)).max(BigInt(0)).min(BigInt(Long.MaxValue)).toLong
    val earningsLimit = Math.max(0L, valuation.annualOperatingProfit) / 4
    Math.min(cashAvailable, earningsLimit)
  }

  def estimateDividend(perShare: BigDecimal, listing: EquityListing, valuation: EquityValuation): Either[String, DividendQuote] = {
    if (perShare <= 0) {
      Left("Enter a dividend per share greater than zero")
    } else {
      val payout = (perShare * BigDecimal(listing.issuedShares))
        .setScale(0, BigDecimal.RoundingMode.CEILING)
      val maximumPayout = maximumDistributableCash(valuation)
      if (payout > BigDecimal(maximumPayout)) {
        Left(s"Dividend exceeds the current payout limit of $$${maximumPayout}")
      } else {
        Right(DividendQuote(perShare, listing.issuedShares, payout.toLong, maximumPayout))
      }
    }
  }

  def estimateBuyback(requestedAmount: Long, listing: EquityListing, valuation: EquityValuation): Either[String, BuybackQuote] = {
    val availableCash = maximumDistributableCash(valuation)
    val maximumShares = if (listing.publicShares <= 0) 0L else Math.max(1L, listing.publicShares / 10)
    val buybackPrice = listing.sharePrice * (BigDecimal(1) + BUYBACK_PREMIUM)
    val affordableShares =
      if (buybackPrice <= 0) 0L
      else (BigDecimal(availableCash) / buybackPrice)
        .setScale(0, BigDecimal.RoundingMode.DOWN)
        .min(BigDecimal(maximumShares))
        .toLong
    val sharesAvailable = Math.min(maximumShares, affordableShares)
    val maximumCost = (buybackPrice * BigDecimal(sharesAvailable))
      .setScale(0, BigDecimal.RoundingMode.CEILING)
      .toLong

    if (listing.publicShares <= 0) {
      Left("There are no publicly held shares available to repurchase")
    } else if (requestedAmount <= 0) {
      Left("Enter a positive buyback amount")
    } else if (sharesAvailable <= 0) {
      Left("Insufficient cash is available for a share repurchase")
    } else {
      val requestedShares = (BigDecimal(requestedAmount) / buybackPrice)
        .setScale(0, BigDecimal.RoundingMode.DOWN)
        .min(BigDecimal(sharesAvailable))
        .toLong
      val shares = requestedShares
      if (shares <= 0) {
        Left("The requested amount is too small to repurchase one share")
      } else {
        val cost = (buybackPrice * BigDecimal(shares))
          .setScale(0, BigDecimal.RoundingMode.CEILING)
          .toLong
        Right(BuybackQuote(shares, buybackPrice, cost, sharesAvailable, maximumCost))
      }
    }
  }

  def nextSharePrice(currentPrice: BigDecimal, fairValuePerShare: BigDecimal, marketShock: BigDecimal): BigDecimal = {
    val safeCurrentPrice = currentPrice.max(MINIMUM_SHARE_PRICE)
    val valuationGap = (fairValuePerShare / safeCurrentPrice - 1)
      .max(BigDecimal("-0.50"))
      .min(BigDecimal("0.50"))
    val shock = marketShock.max(BigDecimal("-0.025")).min(BigDecimal("0.025"))
    val weeklyReturn = (valuationGap * BigDecimal("0.10") + shock)
      .max(BigDecimal("-0.20"))
      .min(BigDecimal("0.20"))
    (safeCurrentPrice * (BigDecimal(1) + weeklyReturn))
      .max(MINIMUM_SHARE_PRICE)
      .setScale(2, BigDecimal.RoundingMode.HALF_UP)
  }

  def priceAfterIssuance(
    previousPrice: BigDecimal,
    previousShares: Long,
    netProceeds: Long,
    newShares: Long
  ): BigDecimal = {
    if (newShares <= 0 || previousShares <= 0) {
      previousPrice.max(MINIMUM_SHARE_PRICE)
    } else {
      ((previousPrice * BigDecimal(previousShares) + BigDecimal(netProceeds)) /
        BigDecimal(previousShares + newShares))
        .max(MINIMUM_SHARE_PRICE)
        .setScale(2, BigDecimal.RoundingMode.HALF_UP)
    }
  }

  def priceAfterDistribution(previousPrice: BigDecimal, shares: Long, cashPaid: Long): BigDecimal = {
    if (shares <= 0) previousPrice.max(MINIMUM_SHARE_PRICE)
    else ((previousPrice * BigDecimal(shares) - BigDecimal(cashPaid)) / BigDecimal(shares))
      .max(MINIMUM_SHARE_PRICE)
      .setScale(2, BigDecimal.RoundingMode.HALF_UP)
  }

  def priceAfterBuyback(
    previousPrice: BigDecimal,
    previousShares: Long,
    repurchasedShares: Long,
    cashPaid: Long
  ): BigDecimal = {
    val remainingShares = previousShares - repurchasedShares
    if (previousShares <= 0 || remainingShares <= 0) {
      MINIMUM_SHARE_PRICE
    } else {
      ((previousPrice * BigDecimal(previousShares) - BigDecimal(cashPaid)) / BigDecimal(remainingShares))
        .max(MINIMUM_SHARE_PRICE)
        .setScale(2, BigDecimal.RoundingMode.HALF_UP)
    }
  }
}
