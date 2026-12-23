package com.patson.data

import com.patson.data.Constants._
import com.patson.model.CashFlowType
import com.patson.model.bank._
import com.patson.util.AirlineCache

import java.sql.Connection
import scala.collection.mutable.ListBuffer

object EquityMarketSource {
  private def readListing(connection: Connection, airlineId: Int, forUpdate: Boolean = false): Option[EquityListing] = {
    val suffix = if (forUpdate) " FOR UPDATE" else ""
    val statement = connection.prepareStatement(
      "SELECT * FROM " + AIRLINE_EQUITY_TABLE + " WHERE airline = ?" + suffix
    )
    try {
      statement.setInt(1, airlineId)
      val resultSet = statement.executeQuery()
      try {
        if (resultSet.next()) {
          Some(EquityListing(
            airlineId = resultSet.getInt("airline"),
            issuedShares = resultSet.getLong("issued_shares"),
            publicShares = resultSet.getLong("public_shares"),
            sharePrice = resultSet.getBigDecimal("share_price"),
            listingCycle = resultSet.getInt("listing_cycle"),
            lastUpdatedCycle = resultSet.getInt("last_updated_cycle"),
            ticker = Option(resultSet.getString("ticker"))
          ))
        } else {
          None
        }
      } finally {
        resultSet.close()
      }
    } finally {
      statement.close()
    }
  }

  def loadListing(airlineId: Int): Option[EquityListing] = {
    val connection = Meta.getConnection()
    try readListing(connection, airlineId)
    finally connection.close()
  }

  def loadAllListings(): List[EquityListing] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("SELECT airline FROM " + AIRLINE_EQUITY_TABLE)
      val airlineIds = ListBuffer[Int]()
      try {
        val resultSet = statement.executeQuery()
        try {
          while (resultSet.next()) {
            airlineIds += resultSet.getInt("airline")
          }
        } finally {
          resultSet.close()
        }
      } finally {
        statement.close()
      }
      airlineIds.toList.flatMap(readListing(connection, _))
    } finally {
      connection.close()
    }
  }

  def loadHistory(airlineId: Int): List[EquityHistoryEntry] = {
    val connection = Meta.getConnection()
    val entries = ListBuffer[EquityHistoryEntry]()
    try {
      val statement = connection.prepareStatement(
        "SELECT * FROM " + AIRLINE_EQUITY_HISTORY_TABLE + " WHERE airline = ? ORDER BY cycle DESC LIMIT 104"
      )
      try {
        statement.setInt(1, airlineId)
        val resultSet = statement.executeQuery()
        try {
          while (resultSet.next()) {
            entries += EquityHistoryEntry(
              cycle = resultSet.getInt("cycle"),
              issuedShares = resultSet.getLong("issued_shares"),
              publicShares = resultSet.getLong("public_shares"),
              sharePrice = resultSet.getBigDecimal("share_price"),
              marketCapitalization = resultSet.getBigDecimal("market_cap"),
              bookEquity = resultSet.getLong("book_equity"),
              debt = resultSet.getLong("debt"),
              annualOperatingProfit = resultSet.getLong("annual_profit"),
              enterpriseValue = resultSet.getBigDecimal("enterprise_value"),
              annualFreeCashFlow = resultSet.getLong("annual_fcf"),
              freeCashFlowWeeks = resultSet.getInt("fcf_weeks"),
              wacc = resultSet.getBigDecimal("wacc"),
              costOfEquity = resultSet.getBigDecimal("cost_of_equity"),
              costOfDebt = resultSet.getBigDecimal("cost_of_debt"),
              riskFreeRate = resultSet.getBigDecimal("risk_free_rate")
            )
          }
        } finally {
          resultSet.close()
        }
      } finally {
        statement.close()
      }
      entries.toList.reverse
    } finally {
      connection.close()
    }
  }

  def loadActions(airlineId: Int): List[EquityAction] = {
    val connection = Meta.getConnection()
    val actions = ListBuffer[EquityAction]()
    try {
      val statement = connection.prepareStatement(
        "SELECT * FROM " + AIRLINE_EQUITY_ACTION_TABLE +
          " WHERE airline = ? ORDER BY cycle DESC, id DESC LIMIT 20"
      )
      try {
        statement.setInt(1, airlineId)
        val resultSet = statement.executeQuery()
        try {
          while (resultSet.next()) {
            actions += EquityAction(
              airlineId = resultSet.getInt("airline"),
              cycle = resultSet.getInt("cycle"),
              actionType = resultSet.getString("action_type"),
              shares = resultSet.getLong("shares"),
              pricePerShare = resultSet.getBigDecimal("price_per_share"),
              grossAmount = resultSet.getLong("gross_amount"),
              fee = resultSet.getLong("fee"),
              cashAmount = resultSet.getLong("cash_amount"),
              perShareAmount = resultSet.getBigDecimal("per_share_amount")
            )
          }
        } finally {
          resultSet.close()
        }
      } finally {
        statement.close()
      }
      actions.toList
    } finally {
      connection.close()
    }
  }

  /** net cash received (positive) or paid (negative) over the listing's life, by action type */
  def loadCashByActionType(airlineId: Int): Map[String, Long] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(
        "SELECT action_type, SUM(cash_amount) FROM " + AIRLINE_EQUITY_ACTION_TABLE + " WHERE airline = ? GROUP BY action_type"
      )
      try {
        statement.setInt(1, airlineId)
        val resultSet = statement.executeQuery()
        val totals = scala.collection.mutable.Map[String, Long]()
        while (resultSet.next()) totals.put(resultSet.getString(1), resultSet.getLong(2))
        totals.toMap
      } finally {
        statement.close()
      }
    } finally {
      connection.close()
    }
  }

  /** dividends paid on one share since the IPO, by airline. Airlines that never paid one are left out */
  def loadDividendsPerShare(): Map[Int, BigDecimal] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(
        "SELECT a.airline, SUM(a.per_share_amount) FROM " + AIRLINE_EQUITY_ACTION_TABLE + " a " +
          "JOIN " + AIRLINE_EQUITY_TABLE + " e ON e.airline = a.airline AND a.cycle >= e.listing_cycle " + //actions outlive a rebuilt airline
          "WHERE a.action_type = 'DIVIDEND' GROUP BY a.airline"
      )
      try {
        val resultSet = statement.executeQuery()
        val dividends = scala.collection.mutable.Map[Int, BigDecimal]()
        while (resultSet.next()) dividends.put(resultSet.getInt(1), resultSet.getBigDecimal(2))
        dividends.toMap
      } finally {
        statement.close()
      }
    } finally {
      connection.close()
    }
  }

  /** why a listed airline cannot sell new shares yet */
  def loadIssueRestriction(listing: EquityListing, currentCycle: Int): Option[String] = {
    val connection = Meta.getConnection()
    try issueRestriction(connection, listing, currentCycle)
    finally connection.close()
  }

  private def issueRestriction(connection: Connection, listing: EquityListing, currentCycle: Int): Option[String] = {
    val statement = connection.prepareStatement(
      "SELECT MAX(cycle) FROM " + AIRLINE_EQUITY_ACTION_TABLE + " WHERE airline = ? AND action_type = 'SEASONED_EQUITY'"
    )
    try {
      statement.setInt(1, listing.airlineId)
      val resultSet = statement.executeQuery()
      resultSet.next()
      val lastIssueCycle = resultSet.getInt(1) //0 if there has been none
      EquityMarket.issueRestriction(Math.max(listing.listingCycle, lastIssueCycle), currentCycle)
    } finally {
      statement.close()
    }
  }

  def issueIpo(
    airlineId: Int,
    cycle: Int,
    ticker: String,
    offer: EquityOffer,
    valuation: EquityValuation
  ): Either[String, EquityActionResult] = withLockedAirline(airlineId, cycle, "IPO") {
    (connection, balance) =>
      if (readListing(connection, airlineId, forUpdate = true).isDefined) {
        Left("This airline is already publicly listed")
      } else {
        EquityMarket.validateTicker(ticker).flatMap { normalizedTicker =>
          if (tickerExists(connection, normalizedTicker)) {
            Left("That ticker is already in use")
          } else {
            val listing = EquityListing(
              airlineId = airlineId,
              issuedShares = EquityMarket.FOUNDER_SHARES + offer.shares,
              publicShares = offer.shares,
              sharePrice = offer.pricePerShare,
              listingCycle = cycle,
              lastUpdatedCycle = cycle,
              ticker = Some(normalizedTicker)
            )
            val action = EquityAction(
              airlineId, cycle, "IPO", offer.shares, offer.pricePerShare,
              offer.grossProceeds, offer.underwritingFee, offer.netProceeds
            )
            adjustBalance(connection, airlineId, balance, offer.netProceeds).map { _ =>
              insertListing(connection, listing)
              insertAction(connection, action)
              insertCashFlowItem(connection, airlineId, CashFlowType.INITIAL_PUBLIC_OFFERING, offer.netProceeds, cycle)
              saveHistory(connection, listing, valuation.copy(cash = safeAdd(valuation.cash, offer.netProceeds)), cycle)
              EquityActionResult(listing, action)
            }
          }
        }
      }
  }

  def issueSeasonedEquity(
    airlineId: Int,
    cycle: Int,
    requestedAmount: Long,
    valuation: EquityValuation
  ): Either[String, EquityActionResult] = withLockedAirline(airlineId, cycle, "SEASONED_EQUITY") {
    (connection, balance) =>
      readListing(connection, airlineId, forUpdate = true) match {
        case None => Left("An IPO must be completed before a seasoned equity offering")
        case Some(listing) =>
          issueRestriction(connection, listing, cycle).toLeft(()).flatMap(_ => EquityMarket.estimateSeasonedOffer(requestedAmount, listing)).flatMap { offer =>
            val updated = listing.copy(
              issuedShares = listing.issuedShares + offer.shares,
              publicShares = listing.publicShares + offer.shares,
              sharePrice = EquityMarket.priceAfterIssuance(
                listing.sharePrice, listing.issuedShares, offer.netProceeds, offer.shares
              ),
              lastUpdatedCycle = cycle
            )
            val action = EquityAction(
              airlineId, cycle, "SEASONED_EQUITY", offer.shares, offer.pricePerShare,
              offer.grossProceeds, offer.underwritingFee, offer.netProceeds
            )
            adjustBalance(connection, airlineId, balance, offer.netProceeds).map { _ =>
              updateListing(connection, updated)
              insertAction(connection, action)
              insertCashFlowItem(connection, airlineId, CashFlowType.SEASONED_EQUITY, offer.netProceeds, cycle)
              saveHistory(connection, updated, valuation.copy(cash = safeAdd(valuation.cash, offer.netProceeds)), cycle)
              EquityActionResult(updated, action)
            }
          }
      }
  }

  /** hands the creditors of a restructured airline new shares, which dilute the founder and everybody else alike. A private airline gets listed that way */
  def issueToCreditors(airlineId: Int, cycle: Int, sharePercent: Int, equityValue: Long): Either[String, Unit] =
    if (sharePercent <= 0) Right(())
    else withLockedAirline(airlineId, cycle, "RESTRUCTURING") { (connection, _) =>
      val current = readListing(connection, airlineId, forUpdate = true)
      val existingShares = current.map(_.issuedShares).getOrElse(EquityMarket.FOUNDER_SHARES)
      val newShares = (BigDecimal(existingShares) * sharePercent / (100 - sharePercent)).setScale(0, BigDecimal.RoundingMode.HALF_UP).toLong
      val price = (BigDecimal(equityValue) / BigDecimal(existingShares + newShares)).max(EquityMarket.MINIMUM_SHARE_PRICE)
        .setScale(2, BigDecimal.RoundingMode.HALF_UP)
      current match {
        case Some(listing) => updateListing(connection, listing.copy(issuedShares = existingShares + newShares,
          publicShares = listing.publicShares + newShares, sharePrice = price, lastUpdatedCycle = cycle))
        case None => insertListing(connection, EquityListing(airlineId, existingShares + newShares, newShares, price, cycle, cycle))
      }
      insertAction(connection, EquityAction(airlineId, cycle, "RESTRUCTURING", newShares, price, (price * BigDecimal(newShares)).toLong, 0L, 0L))
      Right(())
    }

  def declareDividend(
    airlineId: Int,
    cycle: Int,
    perShare: BigDecimal,
    valuation: EquityValuation
  ): Either[String, EquityActionResult] = withLockedAirline(airlineId, cycle, "DIVIDEND") {
    (connection, balance) =>
      readListing(connection, airlineId, forUpdate = true) match {
        case None => Left("An IPO must be completed before declaring a dividend")
        case Some(listing) =>
          EquityMarket.estimateDividend(perShare, listing, valuation.copy(cash = balance)).flatMap { quote =>
            val updated = listing.copy(
              sharePrice = EquityMarket.priceAfterDistribution(listing.sharePrice, listing.issuedShares, quote.totalPayout),
              lastUpdatedCycle = cycle
            )
            val action = EquityAction(
              airlineId, cycle, "DIVIDEND", listing.issuedShares, perShare,
              quote.totalPayout, 0L, -quote.totalPayout, perShare
            )
            adjustBalance(connection, airlineId, balance, -quote.totalPayout).map { _ =>
              updateListing(connection, updated)
              insertAction(connection, action)
              insertCashFlowItem(connection, airlineId, CashFlowType.DIVIDEND, -quote.totalPayout, cycle)
              saveHistory(connection, updated, valuation.copy(cash = safeAdd(balance, -quote.totalPayout)), cycle)
              EquityActionResult(updated, action)
            }
          }
      }
  }

  def repurchaseShares(
    airlineId: Int,
    cycle: Int,
    requestedAmount: Long,
    valuation: EquityValuation
  ): Either[String, EquityActionResult] = withLockedAirline(airlineId, cycle, "SHARE_BUYBACK") {
    (connection, balance) =>
      readListing(connection, airlineId, forUpdate = true) match {
        case None => Left("An IPO must be completed before repurchasing shares")
        case Some(listing) =>
          EquityMarket.estimateBuyback(requestedAmount, listing, valuation.copy(cash = balance)).flatMap { quote =>
            val updated = listing.copy(
              issuedShares = listing.issuedShares - quote.shares,
              publicShares = listing.publicShares - quote.shares,
              sharePrice = EquityMarket.priceAfterBuyback(
                listing.sharePrice, listing.issuedShares, quote.shares, quote.totalCost
              ),
              lastUpdatedCycle = cycle
            )
            val action = EquityAction(
              airlineId, cycle, "SHARE_BUYBACK", quote.shares, quote.pricePerShare,
              quote.totalCost, 0L, -quote.totalCost
            )
            adjustBalance(connection, airlineId, balance, -quote.totalCost).map { _ =>
              updateListing(connection, updated)
              insertAction(connection, action)
              insertCashFlowItem(connection, airlineId, CashFlowType.SHARE_BUYBACK, -quote.totalCost, cycle)
              saveHistory(connection, updated, valuation.copy(cash = safeAdd(balance, -quote.totalCost)), cycle)
              EquityActionResult(updated, action)
            }
          }
      }
  }

  def updateMarketPrice(
    airlineId: Int,
    valuation: EquityValuation,
    cycle: Int,
    marketShock: BigDecimal
  ): Option[EquityListing] = {
    val connection = Meta.getConnection()
    val previousAutoCommit = connection.getAutoCommit
    connection.setAutoCommit(false)
    var committed = false
    try {
      val updated = readListing(connection, airlineId, forUpdate = true).map { listing =>
        val fairValuePerShare = EquityMarket.fairEquityValue(valuation) / BigDecimal(listing.issuedShares)
        val newListing = listing.copy(
          sharePrice = EquityMarket.nextSharePrice(listing.sharePrice, fairValuePerShare, marketShock),
          lastUpdatedCycle = cycle
        )
        updateListing(connection, newListing)
        saveHistory(connection, newListing, valuation, cycle)
        newListing
      }
      connection.commit()
      committed = true
      updated
    } finally {
      if (!committed) connection.rollback()
      connection.setAutoCommit(previousAutoCommit)
      connection.close()
    }
  }

  def deleteByAirline(airlineId: Int): Unit = {
    val connection = Meta.getConnection()
    val previousAutoCommit = connection.getAutoCommit
    connection.setAutoCommit(false)
    var committed = false
    try {
      val cashFlowStatement = connection.prepareStatement(
        "DELETE FROM " + AIRLINE_CASH_FLOW_ITEM_TABLE + " WHERE airline = ? AND cash_flow_type IN (?, ?, ?, ?)"
      )
      try {
        cashFlowStatement.setInt(1, airlineId)
        cashFlowStatement.setInt(2, CashFlowType.INITIAL_PUBLIC_OFFERING.id)
        cashFlowStatement.setInt(3, CashFlowType.SEASONED_EQUITY.id)
        cashFlowStatement.setInt(4, CashFlowType.DIVIDEND.id)
        cashFlowStatement.setInt(5, CashFlowType.SHARE_BUYBACK.id)
        cashFlowStatement.executeUpdate()
      } finally {
        cashFlowStatement.close()
      }
      val listingStatement = connection.prepareStatement("DELETE FROM " + AIRLINE_EQUITY_TABLE + " WHERE airline = ?")
      try {
        listingStatement.setInt(1, airlineId)
        listingStatement.executeUpdate()
      } finally {
        listingStatement.close()
      }
      connection.commit()
      committed = true
    } finally {
      if (!committed) connection.rollback()
      connection.setAutoCommit(previousAutoCommit)
      connection.close()
    }
  }

  private def withLockedAirline[T](
    airlineId: Int,
    cycle: Int,
    actionType: String
  )(operation: (Connection, Long) => Either[String, T]): Either[String, T] = {
    val connection = Meta.getConnection()
    val previousAutoCommit = connection.getAutoCommit
    connection.setAutoCommit(false)
    var finished = false
    try {
      val balanceStatement = connection.prepareStatement(
        "SELECT balance FROM " + AIRLINE_INFO_TABLE + " WHERE airline = ? FOR UPDATE"
      )
      val balance = try {
        balanceStatement.setInt(1, airlineId)
        val resultSet = balanceStatement.executeQuery()
        try {
          if (resultSet.next()) Some(resultSet.getLong("balance")) else None
        } finally {
          resultSet.close()
        }
      } finally {
        balanceStatement.close()
      }
      val result = balance match {
        case None => Left("Airline financial information was not found")
        case Some(currentBalance) if actionExists(connection, airlineId, cycle, actionType) =>
          Left(s"Only one $actionType action is allowed per simulation cycle")
        case Some(currentBalance) => operation(connection, currentBalance)
      }
      result match {
        case Right(_) =>
          connection.commit()
          finished = true
          AirlineCache.invalidateAirline(airlineId)
        case Left(_) =>
          connection.rollback()
          finished = true
      }
      result
    } finally {
      if (!finished) connection.rollback()
      connection.setAutoCommit(previousAutoCommit)
      connection.close()
    }
  }

  private def actionExists(connection: Connection, airlineId: Int, cycle: Int, actionType: String): Boolean = {
    val statement = connection.prepareStatement(
      "SELECT 1 FROM " + AIRLINE_EQUITY_ACTION_TABLE +
        " WHERE airline = ? AND cycle = ? AND action_type = ? LIMIT 1"
    )
    try {
      statement.setInt(1, airlineId)
      statement.setInt(2, cycle)
      statement.setString(3, actionType)
      val resultSet = statement.executeQuery()
      try resultSet.next()
      finally resultSet.close()
    } finally {
      statement.close()
    }
  }

  private def adjustBalance(connection: Connection, airlineId: Int, balance: Long, delta: Long): Either[String, Unit] = {
    val nextBalance = BigInt(balance) + BigInt(delta)
    if (nextBalance < 0 || nextBalance > BigInt(Long.MaxValue)) {
      Left("The corporate action would exceed the airline's available cash")
    } else {
      val statement = connection.prepareStatement(
        "UPDATE " + AIRLINE_INFO_TABLE + " SET balance = ? WHERE airline = ?"
      )
      try {
        statement.setLong(1, nextBalance.toLong)
        statement.setInt(2, airlineId)
        if (statement.executeUpdate() == 1) Right(())
        else Left("Airline financial information was not found")
      } finally {
        statement.close()
      }
    }
  }

  private def insertListing(connection: Connection, listing: EquityListing): Unit = {
    val statement = connection.prepareStatement(
      "INSERT INTO " + AIRLINE_EQUITY_TABLE +
      "(airline, issued_shares, public_shares, share_price, listing_cycle, last_updated_cycle, ticker) VALUES(?, ?, ?, ?, ?, ?, ?)"
    )
    try {
      statement.setInt(1, listing.airlineId)
      statement.setLong(2, listing.issuedShares)
      statement.setLong(3, listing.publicShares)
      statement.setBigDecimal(4, listing.sharePrice.bigDecimal)
      statement.setInt(5, listing.listingCycle)
      statement.setInt(6, listing.lastUpdatedCycle)
      statement.setString(7, listing.ticker.orNull)
      statement.executeUpdate()
    } finally {
      statement.close()
    }
  }

  private def updateListing(connection: Connection, listing: EquityListing): Unit = {
    val statement = connection.prepareStatement(
      "UPDATE " + AIRLINE_EQUITY_TABLE +
        " SET issued_shares = ?, public_shares = ?, share_price = ?, last_updated_cycle = ? WHERE airline = ?"
    )
    try {
      statement.setLong(1, listing.issuedShares)
      statement.setLong(2, listing.publicShares)
      statement.setBigDecimal(3, listing.sharePrice.bigDecimal)
      statement.setInt(4, listing.lastUpdatedCycle)
      statement.setInt(5, listing.airlineId)
      if (statement.executeUpdate() != 1) {
        throw new IllegalStateException(s"Equity listing for airline ${listing.airlineId} was not found")
      }
    } finally {
      statement.close()
    }
  }

  private def tickerExists(connection: Connection, ticker: String): Boolean = {
    val statement = connection.prepareStatement(
      "SELECT 1 FROM " + AIRLINE_EQUITY_TABLE + " WHERE ticker = ? LIMIT 1 FOR UPDATE"
    )
    try {
      statement.setString(1, ticker)
      val resultSet = statement.executeQuery()
      try resultSet.next()
      finally resultSet.close()
    } finally {
      statement.close()
    }
  }

  private def insertAction(connection: Connection, action: EquityAction): Unit = {
    val statement = connection.prepareStatement(
      "INSERT INTO " + AIRLINE_EQUITY_ACTION_TABLE +
        "(airline, cycle, action_type, shares, price_per_share, gross_amount, fee, cash_amount, per_share_amount) " +
        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)"
    )
    try {
      statement.setInt(1, action.airlineId)
      statement.setInt(2, action.cycle)
      statement.setString(3, action.actionType)
      statement.setLong(4, action.shares)
      statement.setBigDecimal(5, action.pricePerShare.bigDecimal)
      statement.setLong(6, action.grossAmount)
      statement.setLong(7, action.fee)
      statement.setLong(8, action.cashAmount)
      statement.setBigDecimal(9, action.perShareAmount.bigDecimal)
      statement.executeUpdate()
    } finally {
      statement.close()
    }
  }

  private def insertCashFlowItem(
    connection: Connection,
    airlineId: Int,
    cashFlowType: CashFlowType.Value,
    amount: Long,
    cycle: Int
  ): Unit = {
    val statement = connection.prepareStatement(
      "INSERT INTO " + AIRLINE_CASH_FLOW_ITEM_TABLE + "(airline, cash_flow_type, amount, cycle) VALUES(?, ?, ?, ?)"
    )
    try {
      statement.setInt(1, airlineId)
      statement.setInt(2, cashFlowType.id)
      statement.setLong(3, amount)
      statement.setInt(4, cycle)
      statement.executeUpdate()
    } finally {
      statement.close()
    }
  }

  private def saveHistory(
    connection: Connection,
    listing: EquityListing,
    valuation: EquityValuation,
    cycle: Int
  ): Unit = {
    val statement = connection.prepareStatement(
      "REPLACE INTO " + AIRLINE_EQUITY_HISTORY_TABLE +
        "(airline, cycle, issued_shares, public_shares, share_price, market_cap, book_equity, debt, annual_profit, " +
        "enterprise_value, annual_fcf, fcf_weeks, wacc, cost_of_equity, cost_of_debt, risk_free_rate) " +
        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
    )
    try {
      statement.setInt(1, listing.airlineId)
      statement.setInt(2, cycle)
      statement.setLong(3, listing.issuedShares)
      statement.setLong(4, listing.publicShares)
      statement.setBigDecimal(5, listing.sharePrice.bigDecimal)
      statement.setBigDecimal(6, listing.marketCapitalization.bigDecimal)
      statement.setLong(7, valuation.bookEquity)
      statement.setLong(8, valuation.debt)
      statement.setLong(9, valuation.annualOperatingProfit)
      val dcf = EquityMarket.calculateDcfValuation(valuation)
      statement.setBigDecimal(10, dcf.enterpriseValue.bigDecimal)
      statement.setLong(11, valuation.annualFreeCashFlow)
      statement.setInt(12, valuation.freeCashFlowWeeks)
      statement.setBigDecimal(13, dcf.wacc.bigDecimal)
      statement.setBigDecimal(14, dcf.costOfEquity.bigDecimal)
      statement.setBigDecimal(15, dcf.costOfDebt.bigDecimal)
      statement.setBigDecimal(16, valuation.riskFreeRate.bigDecimal)
      statement.executeUpdate()
    } finally {
      statement.close()
    }
  }

  private def safeAdd(left: Long, right: Long): Long =
    (BigInt(left) + BigInt(right)).max(BigInt(Long.MinValue)).min(BigInt(Long.MaxValue)).toLong
}

case class EquityActionResult(listing: EquityListing, action: EquityAction)
