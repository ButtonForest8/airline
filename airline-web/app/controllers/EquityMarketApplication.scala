package controllers

import com.patson.data._
import com.patson.model.{Airline, Bank}
import com.patson.model.bank._
import controllers.AuthenticationObject.AuthenticatedAirline
import javax.inject.Inject
import play.api.data.{Form, Forms}
import play.api.libs.json._
import play.api.mvc.Security.AuthenticatedRequest
import play.api.mvc._

import scala.util.Try

class EquityMarketApplication @Inject()(cc: ControllerComponents) extends AbstractController(cc) {
  case class AmountRequest(requestedAmount: Long)
  case class DividendRequest(perShare: BigDecimal)
  case class IpoRequest(ticker: String)

  private val amountForm = Form(
    Forms.mapping(
      "requestedAmount" -> Forms.longNumber
    )(AmountRequest.apply)(AmountRequest.unapply)
  )

  private val dividendForm = Form(
    Forms.mapping(
      "perShare" -> Forms.bigDecimal
    )(DividendRequest.apply)(DividendRequest.unapply)
  )

  private val ipoForm = Form(
    Forms.mapping(
      "ticker" -> Forms.text
    )(IpoRequest.apply)(IpoRequest.unapply)
  )

  private def valuation(airlineId: Int, currentCycle: Int): EquityValuation =
    EquityValuationSource.load(airlineId, currentCycle)

  private def offerJson(offer: EquityOffer): JsObject = Json.obj(
    "shares" -> offer.shares,
    "pricePerShare" -> offer.pricePerShare,
    "grossProceeds" -> offer.grossProceeds,
    "underwritingFee" -> offer.underwritingFee,
    "netProceeds" -> offer.netProceeds,
    "discountRate" -> offer.discountRate,
    "cappedByShareLimit" -> offer.cappedByShareLimit
  )

  private def wealthJson(wealth: FounderWealth): JsObject = Json.obj("founderWealth" -> Json.obj(
    "stakePercent" -> wealth.stakePercent,
    "sharesValue" -> wealth.sharesValue,
    "dividendsReceived" -> wealth.dividendsReceived,
    "total" -> wealth.total
  ))

  private def actionJson(result: EquityActionResult): JsObject =
    listingJson(result.listing) + ("action" -> Json.obj(
      "type" -> result.action.actionType,
      "cycle" -> result.action.cycle,
      "shares" -> result.action.shares,
      "pricePerShare" -> result.action.pricePerShare,
      "grossAmount" -> result.action.grossAmount,
      "fee" -> result.action.fee,
      "cashAmount" -> result.action.cashAmount,
      "perShareAmount" -> result.action.perShareAmount
    ))

  private def listingJson(listing: EquityListing): JsObject = Json.obj(
    "listed" -> true,
    "ticker" -> listing.ticker,
    "issuedShares" -> listing.issuedShares,
    "publicShares" -> listing.publicShares,
    "publicFloatPercent" -> listing.publicFloatPercent,
    "sharePrice" -> listing.sharePrice,
    "marketCapitalization" -> listing.marketCapitalization
  )

  private def actionResult(result: Either[String, EquityActionResult]): Result = result match {
    case Right(value) => Ok(actionJson(value))
    case Left(reason) => BadRequest(Json.obj("error" -> reason))
  }

  def viewMarket(airlineId: Int) = AuthenticatedAirline(airlineId) { request: AuthenticatedRequest[Any, Airline] =>
    val currentCycle = CycleSource.loadCycle()
    val companyValuation = valuation(request.user.id, currentCycle)
    val dcf = EquityMarket.calculateDcfValuation(companyValuation)
    val baseJson = Json.obj(
      "cash" -> companyValuation.cash,
      "assets" -> companyValuation.assets,
      "debt" -> companyValuation.debt,
      "leaseLiability" -> Bank.getLeaseLiability(request.user.id, currentCycle),
      "bookEquity" -> companyValuation.bookEquity,
      "annualOperatingProfit" -> companyValuation.annualOperatingProfit,
      "annualFreeCashFlow" -> companyValuation.annualFreeCashFlow,
      "freeCashFlowWeeks" -> companyValuation.freeCashFlowWeeks,
      "enterpriseValue" -> dcf.enterpriseValue,
      "estimatedEquityValue" -> dcf.equityValue,
      "riskFreeRate" -> companyValuation.riskFreeRate,
      "costOfEquity" -> dcf.costOfEquity,
      "costOfDebt" -> dcf.costOfDebt,
      "wacc" -> dcf.wacc,
      "currentDebtWeight" -> dcf.currentDebtWeight,
      "targetDebtWeight" -> dcf.optimalDebtWeight,
      "expectedDistressCost" -> dcf.expectedDistressCost,
      "valuationTaxRate" -> companyValuation.taxRate,
      "maximumDividendPayout" -> EquityMarket.maximumDistributableCash(companyValuation)
    )
    val equityJson = EquityMarketSource.loadListing(request.user.id) match {
      case Some(listing) =>
        val dividendsPerShare = EquityMarketSource.loadDividendsPerShare().getOrElse(listing.airlineId, BigDecimal(0))
        baseJson ++ listingJson(listing) ++ wealthJson(EquityMarket.founderWealth(listing, dividendsPerShare)) ++ Json.obj(
          "estimatedEnterpriseValue" -> dcf.enterpriseValue,
          "history" -> Json.toJson(EquityMarketSource.loadHistory(request.user.id).map(historyJson)),
          "actions" -> Json.toJson(EquityMarketSource.loadActions(request.user.id).map(actionHistoryJson))
        )
      case None =>
        val offer = EquityMarket.estimateIpo(companyValuation)
        baseJson ++ wealthJson(EquityMarket.privateFounderWealth(companyValuation)) ++ Json.obj(
          "listed" -> false,
          "founderShares" -> EquityMarket.FOUNDER_SHARES,
          "estimatedEnterpriseValue" -> dcf.enterpriseValue,
          "ipoOffer" -> offerJson(offer)
        )
    }
    Ok(equityJson)
  }

  def viewHistory(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    Ok(Json.toJson(EquityMarketSource.loadHistory(request.user.id).map(historyJson)))
  }

  def getIpoOffer(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    if (EquityMarketSource.loadListing(request.user.id).isDefined) {
      BadRequest(Json.obj("error" -> "This airline is already publicly listed"))
    } else if (shareIssueRestriction(airlineId).isDefined) {
      BadRequest(Json.obj("error" -> shareIssueRestriction(airlineId).get))
    } else {
      val currentCycle = CycleSource.loadCycle()
      val companyValuation = valuation(request.user.id, currentCycle)
      val offer = EquityMarket.estimateIpo(companyValuation)
      val dcf = EquityMarket.calculateDcfValuation(companyValuation)
      Ok(offerJson(offer) ++ Json.obj(
        "enterpriseValue" -> dcf.enterpriseValue,
        "equityValue" -> dcf.equityValue,
        "annualFreeCashFlow" -> companyValuation.annualFreeCashFlow,
        "freeCashFlowWeeks" -> companyValuation.freeCashFlowWeeks,
        "riskFreeRate" -> companyValuation.riskFreeRate,
        "wacc" -> dcf.wacc,
        "costOfEquity" -> dcf.costOfEquity,
        "costOfDebt" -> dcf.costOfDebt,
        "initialPublicFloatPercent" -> JsNumber(
        BigDecimal(EquityMarket.IPO_SHARES) * 100 /
          BigDecimal(EquityMarket.FOUNDER_SHARES + EquityMarket.IPO_SHARES)
        )
      ))
    }
  }

  def issueIpo(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    ipoForm.bindFromRequest().fold(
      formWithErrors => BadRequest(Json.obj("error" -> formWithErrors.errors.map(_.message).mkString("; "))),
      form => {
        val currentCycle = CycleSource.loadCycle()
        val companyValuation = valuation(request.user.id, currentCycle)
        val offer = EquityMarket.estimateIpo(companyValuation)
        actionResult(shareIssueRestriction(airlineId).toLeft(()).flatMap(_ =>
          EquityMarketSource.issueIpo(request.user.id, currentCycle, form.ticker, offer, companyValuation)))
      }
    )
  }

  def getSeasonedOffer(airlineId: Int, requestedAmount: Long) = AuthenticatedAirline(airlineId) { request =>
    EquityMarketSource.loadListing(request.user.id) match {
      case None => BadRequest(Json.obj("error" -> "An IPO must be completed before a seasoned equity offering"))
      case Some(listing) =>
        val offer = shareIssueRestriction(airlineId).orElse(EquityMarketSource.loadIssueRestriction(listing, CycleSource.loadCycle()))
          .toLeft(()).flatMap(_ => EquityMarket.estimateSeasonedOffer(requestedAmount, listing))
        offer match {
          case Right(offer) => Ok(offerJson(offer) + ("founderPercentAfter" -> JsNumber(listing.founderPercentAfterIssuing(offer.shares))))
          case Left(reason) => BadRequest(Json.obj("error" -> reason))
        }
    }
  }

  def issueSeasonedEquity(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    amountForm.bindFromRequest().fold(
      formWithErrors => BadRequest(Json.obj("error" -> formWithErrors.errors.map(_.message).mkString("; "))),
      form => {
        val currentCycle = CycleSource.loadCycle()
        actionResult(shareIssueRestriction(airlineId).toLeft(()).flatMap(_ => EquityMarketSource.issueSeasonedEquity(
          request.user.id,
          currentCycle,
          form.requestedAmount,
          valuation(request.user.id, currentCycle)
        )))
      }
    )
  }

  def getDividendOffer(airlineId: Int, perShare: String) = AuthenticatedAirline(airlineId) { request =>
    parseAmount(perShare) match {
      case None => BadRequest(Json.obj("error" -> "Enter a valid dividend per share"))
      case Some(amount) =>
        EquityMarketSource.loadListing(request.user.id) match {
          case None => BadRequest(Json.obj("error" -> "An IPO must be completed before declaring a dividend"))
          case Some(listing) => unlessRestricted(request.user.id) {
            EquityMarket.estimateDividend(amount, listing, valuation(request.user.id, CycleSource.loadCycle())) match {
              case Right(quote) => Ok(Json.obj(
                "perShare" -> quote.perShare,
                "shares" -> quote.shares,
                "totalPayout" -> quote.totalPayout,
                "maximumPayout" -> quote.maximumPayout
              ))
              case Left(reason) => BadRequest(Json.obj("error" -> reason))
            }
          }
        }
    }
  }

  def declareDividend(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    dividendForm.bindFromRequest().fold(
      formWithErrors => BadRequest(Json.obj("error" -> formWithErrors.errors.map(_.message).mkString("; "))),
      form => {
        val currentCycle = CycleSource.loadCycle()
        unlessRestricted(request.user.id)(actionResult(EquityMarketSource.declareDividend(
          request.user.id,
          currentCycle,
          form.perShare,
          valuation(request.user.id, currentCycle)
        )))
      }
    )
  }

  def getBuybackOffer(airlineId: Int, requestedAmount: Long) = AuthenticatedAirline(airlineId) { request =>
    EquityMarketSource.loadListing(request.user.id) match {
      case None => BadRequest(Json.obj("error" -> "An IPO must be completed before repurchasing shares"))
      case Some(listing) => unlessRestricted(request.user.id) {
        EquityMarket.estimateBuyback(requestedAmount, listing, valuation(request.user.id, CycleSource.loadCycle())) match {
          case Right(quote) => Ok(Json.obj(
            "shares" -> quote.shares,
            "pricePerShare" -> quote.pricePerShare,
            "totalCost" -> quote.totalCost,
            "maximumShares" -> quote.maximumShares,
            "maximumCost" -> quote.maximumCost
          ))
          case Left(reason) => BadRequest(Json.obj("error" -> reason))
        }
      }
    }
  }

  def repurchaseShares(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    amountForm.bindFromRequest().fold(
      formWithErrors => BadRequest(Json.obj("error" -> formWithErrors.errors.map(_.message).mkString("; "))),
      form => {
        val currentCycle = CycleSource.loadCycle()
        unlessRestricted(request.user.id)(actionResult(EquityMarketSource.repurchaseShares(
          request.user.id,
          currentCycle,
          form.requestedAmount,
          valuation(request.user.id, currentCycle)
        )))
      }
    )
  }

  private def shareIssueRestriction(airlineId: Int): Option[String] =
    CreditSource.loadStanding(airlineId, CycleSource.loadCycle()).shareIssueRestriction

  /** bond and loan covenants can forbid handing cash to shareholders */
  private def unlessRestricted(airlineId: Int)(action: => Result): Result =
    CreditSource.loadStanding(airlineId, CycleSource.loadCycle()).payoutRestriction match {
      case Some(reason) => BadRequest(Json.obj("error" -> reason))
      case None => action
    }

  private def parseAmount(value: String): Option[BigDecimal] =
    Try(BigDecimal(value)).toOption.filter(_ > 0)

  private def historyJson(entry: EquityHistoryEntry): JsObject = Json.obj(
    "cycle" -> entry.cycle,
    "issuedShares" -> entry.issuedShares,
    "publicShares" -> entry.publicShares,
    "sharePrice" -> entry.sharePrice,
    "marketCapitalization" -> entry.marketCapitalization,
    "bookEquity" -> entry.bookEquity,
    "debt" -> entry.debt,
    "annualOperatingProfit" -> entry.annualOperatingProfit,
    "enterpriseValue" -> entry.enterpriseValue,
    "annualFreeCashFlow" -> entry.annualFreeCashFlow,
    "freeCashFlowWeeks" -> entry.freeCashFlowWeeks,
    "wacc" -> entry.wacc,
    "costOfEquity" -> entry.costOfEquity,
    "costOfDebt" -> entry.costOfDebt,
    "riskFreeRate" -> entry.riskFreeRate
  )

  private def actionHistoryJson(action: EquityAction): JsObject = Json.obj(
    "cycle" -> action.cycle,
    "type" -> action.actionType,
    "shares" -> action.shares,
    "pricePerShare" -> action.pricePerShare,
    "grossAmount" -> action.grossAmount,
    "fee" -> action.fee,
    "cashAmount" -> action.cashAmount,
    "perShareAmount" -> action.perShareAmount
  )
}
