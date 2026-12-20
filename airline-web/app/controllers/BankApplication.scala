package controllers

import com.patson.data.{AirlineSource, BankSource, CycleSource}
import com.patson.model.{Loan, _}
import com.patson.model.bank.{BondMarket, CorporateBond}
import com.patson.model.bank.LoanInterestRate
import controllers.AuthenticationObject.AuthenticatedAirline
import javax.inject.Inject
import play.api.data.{Form, Forms}
import play.api.libs.json._
import play.api.mvc.Security.AuthenticatedRequest
import play.api.mvc._

import scala.math.BigDecimal.int2bigDecimal



class BankApplication @Inject()(cc: ControllerComponents) extends AbstractController(cc) {
  implicit object LoanInterestRateWrites extends Writes[LoanInterestRate] {
    def writes(rate: LoanInterestRate): JsValue = {

      JsObject(List(
        "rate" -> JsNumber(rate.annualRate),
        "cycle" -> JsNumber(rate.cycle)))

    }
  }

  case class LoanRequest(requestedAmount: Long, requestedTerm: Int)
  case class BondRequest(requestedAmount: Long, requestedTerm: Int)
  val loanForm = Form(
    Forms.mapping(
      "requestedAmount" -> Forms.longNumber,
      "requestedTerm" -> Forms.number
    )(LoanRequest.apply)(LoanRequest.unapply)
  )
  val bondForm = Form(
    Forms.mapping(
      "requestedAmount" -> Forms.longNumber,
      "requestedTerm" -> Forms.number
    )(BondRequest.apply)(BondRequest.unapply)
  )

  private def bondJson(bond: CorporateBond, currentCycle: Int): JsObject = {
    Json.obj(
      "id" -> bond.id,
      "principal" -> bond.principal,
      "annualYield" -> bond.annualYield,
      "underwritingFee" -> bond.underwritingFee,
      "weeklyCoupon" -> bond.weeklyCoupon,
      "issueCycle" -> bond.issueCycle,
      "settlementCycle" -> bond.settlementCycle,
      "maturityCycle" -> bond.maturityCycle,
      "autoRenew" -> bond.autoRenew,
      "remainingTerm" -> Math.max(0, bond.maturityCycle - currentCycle),
      "status" -> (if (currentCycle < bond.settlementCycle) "Pending settlement" else "Outstanding")
    )
  }

  def viewLoans(airlineId : Int) = AuthenticatedAirline(airlineId) { request : AuthenticatedRequest[Any, Airline] =>
    Ok(Json.toJson(BankSource.loadLoansByAirline(request.user.id))(Writes.list(new LoanWrites(CycleSource.loadCycle()))))
  }
  
  def takeOutLoan(airlineId : Int) = AuthenticatedAirline(airlineId) { implicit request =>
    val LoanRequest(requestedAmount, requestedTerm) = loanForm.bindFromRequest().get
    val loanReply = Bank.getMaxLoan(airlineId)
    val currentCycle = CycleSource.loadCycle()
    if (loanReply.rejectionOption.isDefined) {
      BadRequest("Loan rejected [" + requestedAmount + "] reason [" + loanReply.rejectionOption.get + "]")
    } else {
      if (requestedAmount < Bank.MIN_LOAN_AMOUNT) {
        BadRequest("Borrowing [" + requestedAmount + "] which is invalid")
      } else if (requestedAmount > loanReply.maxLoan) {
        BadRequest("Borrowing [" + requestedAmount + "] which is above limit [" + loanReply.maxLoan + "]")
      } else {
        Bank.getLoanOptions(requestedAmount).find( loanOption => loanOption.term == requestedTerm) match {
          case Some(loan) =>
            BankSource.saveLoan(loan.copy(airlineId = request.user.id, creationCycle = currentCycle))
            AirlineSource.adjustAirlineBalance(request.user.id, loan.principal)
            AirlineSource.saveCashFlowItem(
              AirlineCashFlowItem(request.user.id, CashFlowType.LOAN_PROCEEDS, loan.principal)
            )
            Ok(Json.toJson(loan)(new LoanWrites(currentCycle)))
          case None => BadRequest("Bad loan term [" + requestedTerm + "]")
        }
      }
    }
  }
  
  def getLoanOptions(airlineId : Int, loanAmount : Long) = AuthenticatedAirline(airlineId) { request =>
    val loanReply = Bank.getMaxLoan(request.user.id)
    if (loanAmount <= loanReply.maxLoan) {
      val options = Bank.getLoanOptions(loanAmount)
      Ok(Json.toJson(options)(Writes.list(new LoanWrites(CycleSource.loadCycle()))))
    } else {
      BadRequest("Borrowing [" + loanAmount + "] which is above limit [" + loanReply.maxLoan + "]")
    }
    
  }
  
  def getMaxLoan(airlineId : Int) = AuthenticatedAirline(airlineId) { request =>
    val loanReply = Bank.getMaxLoan(request.user.id)
    var result = Json.obj("maxAmount" -> JsNumber(loanReply.maxLoan)).asInstanceOf[JsObject]
    loanReply.rejectionOption.foreach { rejection =>
      result = result + ("rejection" -> JsString(rejection))
    }
    Ok(result)
  }
  
  def repayLoan(airlineId : Int, loanId : Int) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    BankSource.loadLoanById(loanId) match {
      case Some(loan) => { 
        if (loan.airlineId != request.user.id) {
          BadRequest("Cannot repay loan not owned by this airline") 
        } else {
          val balance = request.user.getBalance()
          if (balance < loan.earlyRepayment(currentCycle)) {
            BadRequest("Not enough cash to repay this loan")
          } else {
            val repayment = loan.earlyRepayment(currentCycle)
            val principal = loan.remainingPrincipal(currentCycle)
            val interestAndFee = repayment - principal
            AirlineSource.adjustAirlineBalance(request.user.id, -1 * repayment)
            AirlineSource.saveCashFlowItem(
              AirlineCashFlowItem(request.user.id, CashFlowType.LOAN_PRINCIPAL_REPAYMENT, -principal)
            )
            if (interestAndFee > 0) {
              AirlineSource.saveCashFlowItem(
                AirlineCashFlowItem(request.user.id, CashFlowType.LOAN_INTEREST_PAYMENT, -interestAndFee)
              )
            }
            BankSource.deleteLoan(loanId)
            Ok
          }
        }
      }
      case None => NotFound
    }
  }

  def getLoanInterestRates() = Action {
    val currentCycle = CycleSource.loadCycle()
    val rates = BankSource.loadLoanInterestRatesFromCycle(currentCycle - 100).sortBy(_.cycle)
    Ok(Json.toJson(rates))
  }

  def getBondMarket(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    Bank.getBondMarket(request.user.id, currentCycle) match {
      case Left(reason) => ServiceUnavailable(reason)
      case Right(market) =>
        Ok(Json.obj(
          "sofr" -> market.sofr,
          "maxIssueAmount" -> market.maxIssueAmount,
          "outstandingDebt" -> market.outstandingDebt,
          "assetBase" -> market.assetBase,
          "annualOperatingProfit" -> market.annualOperatingProfit,
          "outstandingBondCount" -> market.outstandingBondCount,
          "terms" -> BondMarket.TERMS
        ))
    }
  }

  def getBondOffer(airlineId: Int, requestedAmount: Long, requestedTerm: Int) =
    AuthenticatedAirline(airlineId) { request =>
      val currentCycle = CycleSource.loadCycle()
      Bank.getBondMarket(request.user.id, currentCycle) match {
        case Left(reason) => ServiceUnavailable(reason)
        case Right(market) =>
          BondMarket.estimateOffer(requestedAmount, requestedTerm, market) match {
            case Left(reason) =>
              BadRequest(Json.obj("rejection" -> reason, "maxIssueAmount" -> market.maxIssueAmount))
            case Right(offer) =>
              Ok(Json.obj(
                "principal" -> offer.principal,
                "term" -> offer.term,
                "sofr" -> offer.sofr,
                "annualYield" -> offer.annualYield,
                "underwritingFee" -> offer.underwritingFee,
                "netProceeds" -> offer.netProceeds,
                "weeklyCoupon" -> offer.weeklyCoupon,
                "debtToAssetRatio" -> offer.debtToAssetRatio,
                "maxIssueAmount" -> market.maxIssueAmount
              ))
          }
      }
    }

  def viewBonds(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    Ok(Json.toJson(BankSource.loadCorporateBondsByAirline(request.user.id).map(bondJson(_, currentCycle))))
  }

  def setBondAutoRenew(airlineId: Int, bondId: Int) = AuthenticatedAirline(airlineId) { request =>
    val enabledValue = request.body.asFormUrlEncoded.flatMap(_.get("enabled").flatMap(_.headOption))
    enabledValue match {
      case Some(value) if value == "true" || value == "false" =>
        val enabled = value == "true"
        val currentCycle = CycleSource.loadCycle()
        BankSource.loadCorporateBondsByAirline(request.user.id).find(_.id == bondId) match {
          case None => NotFound
          case Some(bond) if bond.maturityCycle <= currentCycle =>
            BadRequest("Cannot change auto-renewal after a bond has matured")
          case Some(bond) =>
            BankSource.updateCorporateBondAutoRenew(bondId, enabled)
            Ok(bondJson(bond.copy(autoRenew = enabled), currentCycle))
        }
      case _ => BadRequest("Provide enabled=true or enabled=false")
    }
  }

  def issueBond(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    bondForm.bindFromRequest().fold(
      formWithErrors => BadRequest(formWithErrors.errors.map(error => s"${error.key}: ${error.message}").mkString("; ")),
      bondRequest => {
        val currentCycle = CycleSource.loadCycle()
        Bank.getBondMarket(request.user.id, currentCycle) match {
          case Left(reason) => ServiceUnavailable(reason)
          case Right(market) =>
            BondMarket.estimateOffer(bondRequest.requestedAmount, bondRequest.requestedTerm, market) match {
              case Left(reason) => BadRequest(reason)
              case Right(offer) =>
                val settlementCycle = currentCycle + 1
                val bond = BankSource.saveCorporateBond(CorporateBond(
                  airlineId = request.user.id,
                  principal = offer.principal,
                  annualYield = offer.annualYield,
                  issueCycle = currentCycle,
                  settlementCycle = settlementCycle,
                  maturityCycle = settlementCycle + offer.term,
                  lastPaymentCycle = currentCycle,
                  underwritingFee = offer.underwritingFee
                ))
                Ok(bondJson(bond, currentCycle) + ("netProceeds" -> JsNumber(offer.netProceeds)))
            }
        }
      }
    )
  }
}
