package controllers

import com.patson.data.{AirlineSource, BankSource, CreditSource, CycleSource, InsolvencySource}
import com.patson.model.{Loan, _}
import com.patson.model.bank._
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

  case class LoanRequest(requestedAmount: Long, requestedTerm: Int, leverageCovenant: Boolean, cashCovenant: Boolean)
  case class BondRequest(requestedAmount: Long, requestedTerm: Int, debtLimit: Boolean, payoutLimit: Boolean, noNewLoans: Boolean,
                         callable: Boolean, junior: Boolean)
  val loanForm = Form(
    Forms.mapping(
      "requestedAmount" -> Forms.longNumber,
      "requestedTerm" -> Forms.number,
      "leverageCovenant" -> Forms.boolean,
      "cashCovenant" -> Forms.boolean
    )(LoanRequest.apply)(LoanRequest.unapply)
  )
  val bondForm = Form(
    Forms.mapping(
      "requestedAmount" -> Forms.longNumber,
      "requestedTerm" -> Forms.number,
      "debtLimit" -> Forms.boolean,
      "payoutLimit" -> Forms.boolean,
      "noNewLoans" -> Forms.boolean,
      "callable" -> Forms.boolean,
      "junior" -> Forms.boolean
    )(BondRequest.apply)(BondRequest.unapply)
  )

  /** what a make-whole payment is discounted at; the past week's rate stands in until the new one is known */
  private def loadSofr(currentCycle: Int): Option[BigDecimal] =
    BankSource.loadLoanInterestRateByCycle(currentCycle).orElse(BankSource.loadLoanInterestRateByCycle(currentCycle - 1)).map(_.annualRate)

  private def bondJson(bond: CorporateBond, currentCycle: Int, sofr: Option[BigDecimal]): JsObject = {
    val redemptionPremium = sofr.map(bond.redemptionPremium(currentCycle, _))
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
      "status" -> (if (currentCycle < bond.settlementCycle) "Pending settlement" else "Outstanding"),
      "terms" -> (List(
        if (bond.junior) "Junior" else "Senior",
        if (bond.isCallable(currentCycle)) "Callable now" else bond.firstCallCycle.fold("Not callable")(cycle => s"Callable from cycle $cycle")
      ) ++ bondCovenantNames(bond.covenants)),
      "isMakeWhole" -> !bond.isCallable(currentCycle),
      "redemptionPremium" -> redemptionPremium,
      "redemptionAmount" -> redemptionPremium.map(bond.principal + _)
    )
  }

  private def bondCovenantNames(covenants: BondCovenants): List[String] = List(
    covenants.debtLimit.map(limit => s"Debt limit ${limit}x"),
    covenants.payoutLimit.map(limit => s"Payout limit ${limit}x"),
    Option.when(covenants.noNewLoans)("No new bank loans")
  ).flatten

  private def leverageText(leverage: Option[Double]): String = leverage.map(value => f"$value%.1fx").getOrElse("No earnings")

  /** the rating, what it is based on, and every promise in force */
  def getCredit(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    val standing = CreditSource.loadStanding(request.user.id, currentCycle)
    val assessment = standing.assessment
    val profile = standing.profile
    val weeksToReview = CreditRating.REVIEW_INTERVAL - currentCycle % CreditRating.REVIEW_INTERVAL

    def covenantJson(debt: String, promise: String, limit: String, current: String, status: String, detail: String) =
      Json.obj("debt" -> debt, "promise" -> promise, "limit" -> limit, "current" -> current, "status" -> status, "detail" -> detail)

    val loanCovenants = standing.loans.flatMap { loan =>
      val debt = s"${Money.short(loan.principal)} loan"
      val nextTest = s"Next test in ${Covenants.weeksToNextTest(loan.creationCycle, currentCycle)} weeks"
      def status(met: Boolean) =
        if (met) "OK" else if (loan.failedTests >= Covenants.FAILED_TESTS_TO_DEFAULT) "Default" else if (loan.failedTests > 0) "Breach" else "At risk"
      def detail(met: Boolean) =
        if (met || loan.failedTests == 0) nextTest
        else s"$nextTest. Failed ${loan.failedTests} so far, rate raised by ${(Covenants.stepUp(loan.failedTests) * 100).toInt}%"
      loan.covenants.maxLeverage.toList.map { limit =>
        val met = profile.meetsLeverage(limit)
        covenantJson(debt, "Leverage cap", s"at most ${limit}x", leverageText(profile.leverage), status(met), detail(met))
      } ++ loan.covenants.minCash.toList.map { minimum =>
        val met = profile.cash >= minimum
        covenantJson(debt, "Minimum cash", s"at least ${Money.short(minimum)}", Money.short(profile.cash), status(met), detail(met))
      }
    }
    val bondCovenants = standing.bonds.flatMap { bond =>
      val debt = s"${Money.short(bond.principal)} bond"
      val current = leverageText(profile.leverage)
      def limitJson(promise: String, limit: BigDecimal, blocked: String) = {
        val (status, detail) =
          if (standing.limitsSuspended) ("Suspended", "Does not apply while you are investment grade")
          else if (profile.meetsLeverage(limit)) ("OK", "Falls away at investment grade (BBB-)")
          else ("Blocking", blocked)
        covenantJson(debt, promise, s"at most ${limit}x", current, status, detail)
      }
      bond.covenants.debtLimit.toList.map(limitJson("Debt limit", _, "No new loans or bonds until leverage falls")) ++
        bond.covenants.payoutLimit.toList.map(limitJson("Payout limit", _, "No dividends or buybacks until leverage falls")) ++
        Option.when(bond.covenants.noNewLoans)(covenantJson(debt, "No new bank loans", "none", "-", "Active", "Until this bond is repaid")).toList
    }

    Ok(Json.obj(
      "rating" -> standing.published.map(_.label),
      "investmentGrade" -> standing.published.exists(_.isInvestmentGrade),
      "outlook" -> standing.published.map(CreditRating.outlook(_, assessment.rating)),
      "indicatedRating" -> assessment.rating.label,
      "score" -> assessment.score,
      "cap" -> assessment.cap,
      "weeksToReview" -> weeksToReview,
      "spread" -> standing.rating.spread,
      "factors" -> assessment.factors.map(factor => Json.obj("name" -> factor.name, "value" -> factor.value, "score" -> factor.score,
        "weight" -> factor.weight, "description" -> factor.description)),
      "covenants" -> (loanCovenants ++ bondCovenants),
      "history" -> CreditSource.loadRatingActions(request.user.id).take(8).map(action => Json.obj("cycle" -> action.cycle,
        "rating" -> action.rating.label, "previous" -> action.previous.map(_.label),
        "change" -> action.previous.map(previous => if (action.rating.isWorseThan(previous)) "Downgrade" else "Upgrade")))
    ))
  }

  def viewLoans(airlineId : Int) = AuthenticatedAirline(airlineId) { request : AuthenticatedRequest[Any, Airline] =>
    Ok(Json.toJson(BankSource.loadLoansByAirline(request.user.id))(Writes.list(new LoanWrites(CycleSource.loadCycle()))))
  }
  
  def takeOutLoan(airlineId : Int) = AuthenticatedAirline(airlineId) { implicit request =>
    val LoanRequest(requestedAmount, requestedTerm, leverageCovenant, cashCovenant) = loanForm.bindFromRequest().get
    val currentCycle = CycleSource.loadCycle()
    val standing = CreditSource.loadStanding(request.user.id, currentCycle)
    val loanReply = Bank.getMaxLoan(standing, currentCycle)
    if (loanReply.rejectionOption.isDefined) {
      BadRequest("Loan rejected [" + requestedAmount + "] reason [" + loanReply.rejectionOption.get + "]")
    } else {
      if (requestedAmount < Bank.MIN_LOAN_AMOUNT) {
        BadRequest("Borrowing [" + requestedAmount + "] which is invalid")
      } else if (requestedAmount > loanReply.maxLoan) {
        BadRequest("Borrowing [" + requestedAmount + "] which is above limit [" + loanReply.maxLoan + "]")
      } else {
        Bank.getLoanQuote(standing, requestedAmount, LoanCovenantChoice(leverageCovenant, cashCovenant), currentCycle).toOption
          .flatMap(_.options.find(_.term == requestedTerm)) match {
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
  
  def getLoanOptions(airlineId : Int, loanAmount : Long, leverageCovenant : Boolean, cashCovenant : Boolean) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    val standing = CreditSource.loadStanding(request.user.id, currentCycle)
    val loanReply = Bank.getMaxLoan(standing, currentCycle)
    if (loanAmount <= loanReply.maxLoan) {
      Bank.getLoanQuote(standing, loanAmount, LoanCovenantChoice(leverageCovenant, cashCovenant), currentCycle) match {
        case Left(reason) => ServiceUnavailable(reason)
        case Right(quote) =>
          def covenantJson(terms : Either[String, String], discount : BigDecimal) =
            Json.obj("terms" -> terms.toOption, "unavailable" -> terms.left.toOption, "discount" -> discount)
          Ok(Json.obj(
            "options" -> Json.toJson(quote.options)(Writes.list(new LoanWrites(currentCycle))),
            "leverageCovenant" -> covenantJson(quote.leverageLimit.map(limit => s"${limit}x"), quote.leverageDiscount),
            "cashCovenant" -> covenantJson(quote.minimumCash.map(Money.short), quote.cashDiscount),
            "ratingAfter" -> quote.ratingAfterBorrowing.label,
            "leverageAfter" -> leverageText(quote.leverageAfterBorrowing)
          ))
      }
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
          if (InsolvencySource.isProtected(airlineId)) {
            BadRequest("Old debts cannot be repaid under bankruptcy protection")
          } else if (balance < loan.earlyRepayment(currentCycle)) {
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
          "senior" -> bondCapacityJson(market),
          "junior" -> bondCapacityJson(market.copy(junior = true)),
          "outstandingBondCount" -> market.outstandingBondCount,
          "terms" -> BondMarket.TERMS
        ))
    }
  }

  /** how much of one kind of bond the market would buy, how that follows from the airline's numbers, and why it may be nothing */
  private def bondCapacityJson(market: BondMarketSnapshot): JsObject = {
    val standing = market.standing
    val profile = standing.profile
    val advanceRate = DebtPricing.advanceRate(standing.rating)
    Json.obj(
      "maxIssueAmount" -> market.maxIssueAmount,
      "closedReasons" -> market.closedReasons,
      "rating" -> standing.rating.label,
      "cash" -> Math.max(0L, profile.cash),
      "ownedAssets" -> profile.collateral,
      "leasedAssets" -> profile.leasedAssets,
      "advanceRate" -> advanceRate,
      "assetCredit" -> (BigDecimal(profile.assetBase) * advanceRate).toLong,
      "profitCredit" -> DebtPricing.profitCredit(profile).toLong,
      "annualOperatingProfit" -> profile.annualOperatingProfit,
      "debt" -> profile.debt,
      "room" -> DebtPricing.debtRoom(standing).toLong,
      "debtLimitRoom" -> standing.debtHeadroom,
      "juniorRoom" -> Option.when(market.junior)(JuniorDebt.headroom(profile))
    )
  }

  /** what senior and junior bonds of this size would yield for every term, whether or not the market would take them now */
  def getBondYieldCurve(airlineId: Int, requestedAmount: Long, debtLimit: Boolean, payoutLimit: Boolean, noNewLoans: Boolean, callable: Boolean) =
    AuthenticatedAirline(airlineId) { request =>
      Bank.getBondMarket(request.user.id, CycleSource.loadCycle()) match {
        case Left(reason) => ServiceUnavailable(reason)
        case Right(market) =>
          val principal = Math.min(BondMarket.MAX_BOND_AMOUNT, Math.max(BondMarket.MIN_BOND_AMOUNT, requestedAmount))
          val choice = BondCovenantChoice(debtLimit, payoutLimit, noNewLoans)
          def curveJson(snapshot: BondMarketSnapshot) = BondMarket.yieldCurve(principal, snapshot, choice, callable)
            .map { case (term, annualYield) => Json.obj("term" -> term, "annualYield" -> annualYield) }
          Ok(Json.obj("principal" -> principal, "senior" -> curveJson(market), "junior" -> curveJson(market.copy(junior = true))))
      }
    }

  def getBondOffer(airlineId: Int, requestedAmount: Long, requestedTerm: Int, debtLimit: Boolean, payoutLimit: Boolean, noNewLoans: Boolean, callable: Boolean, junior: Boolean) =
    AuthenticatedAirline(airlineId) { request =>
      val currentCycle = CycleSource.loadCycle()
      Bank.getBondMarket(request.user.id, currentCycle, junior = junior) match {
        case Left(reason) => ServiceUnavailable(reason)
        case Right(market) =>
          BondMarket.estimateOffer(requestedAmount, requestedTerm, market, BondCovenantChoice(debtLimit, payoutLimit, noNewLoans), callable) match {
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
                "covenants" -> bondCovenantNames(offer.covenants),
                "covenantDiscount" -> offer.covenantDiscount,
                "firstCallAfter" -> offer.firstCallAfter,
                "callExtraYield" -> offer.callExtraYield,
                "junior" -> offer.junior,
                "juniorExtraYield" -> offer.juniorExtraYield,
                "ratingAfter" -> offer.ratingAfterIssue.label,
                "leverageAfter" -> leverageText(offer.leverageAfterIssue),
                "maxIssueAmount" -> market.maxIssueAmount
              ))
          }
      }
    }

  def viewBonds(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    val sofr = loadSofr(currentCycle)
    Ok(Json.toJson(BankSource.loadCorporateBondsByAirline(request.user.id).map(bondJson(_, currentCycle, sofr))))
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
            Ok(bondJson(bond.copy(autoRenew = enabled), currentCycle, loadSofr(currentCycle)))
        }
      case _ => BadRequest("Provide enabled=true or enabled=false")
    }
  }

  /** repays a bond before maturity, which also ends its covenants */
  def redeemBond(airlineId: Int, bondId: Int) = AuthenticatedAirline(airlineId) { request =>
    val currentCycle = CycleSource.loadCycle()
    BankSource.loadCorporateBondsByAirline(request.user.id).find(_.id == bondId) match {
      case None => NotFound
      case Some(_) if InsolvencySource.isProtected(airlineId) => BadRequest("Old debts cannot be repaid under bankruptcy protection")
      case Some(bond) if currentCycle < bond.settlementCycle => BadRequest("This bond has not settled yet")
      case Some(bond) if bond.maturityCycle <= currentCycle => BadRequest("This bond has already matured")
      case Some(bond) => loadSofr(currentCycle).map(bond.redemptionPremium(currentCycle, _)) match {
        case None => ServiceUnavailable(Bank.BOND_MARKET_RATE_UNAVAILABLE)
        case Some(premium) => if (request.user.getBalance() < bond.principal + premium) {
          BadRequest("Not enough cash to redeem this bond")
        } else {
          BankSource.deleteCorporateBond(bond.id)
          AirlineSource.adjustAirlineBalance(request.user.id, -(bond.principal + premium))
          AirlineSource.saveCashFlowItem(AirlineCashFlowItem(request.user.id, CashFlowType.LOAN_PRINCIPAL_REPAYMENT, -bond.principal))
          if (premium > 0) {
            AirlineSource.saveCashFlowItem(AirlineCashFlowItem(request.user.id, CashFlowType.LOAN_INTEREST_PAYMENT, -premium))
          }
          //the part of the underwriting fee that was still to be expensed; it was paid at issue, so it moves no cash
          val unamortizedFee = bond.principal - bond.carryingAmount(currentCycle)
          if (unamortizedFee > 0) {
            AirlineSource.saveTransaction(AirlineTransaction(request.user.id, TransactionType.CAPITAL_GAIN, -unamortizedFee))
          }
          Ok(Json.obj("principal" -> bond.principal, "premium" -> premium))
        }
      }
    }
  }

  def issueBond(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    bondForm.bindFromRequest().fold(
      formWithErrors => BadRequest(formWithErrors.errors.map(error => s"${error.key}: ${error.message}").mkString("; ")),
      bondRequest => {
        val currentCycle = CycleSource.loadCycle()
        Bank.getBondMarket(request.user.id, currentCycle, junior = bondRequest.junior) match {
          case Left(reason) => ServiceUnavailable(reason)
          case Right(market) =>
            BondMarket.estimateOffer(bondRequest.requestedAmount, bondRequest.requestedTerm, market,
              BondCovenantChoice(bondRequest.debtLimit, bondRequest.payoutLimit, bondRequest.noNewLoans), bondRequest.callable) match {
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
                  underwritingFee = offer.underwritingFee,
                  covenants = offer.covenants,
                  firstCallCycle = offer.firstCallAfter.map(settlementCycle + _),
                  junior = offer.junior
                ))
                Ok(bondJson(bond, currentCycle, Some(market.sofr)) + ("netProceeds" -> JsNumber(offer.netProceeds)))
            }
        }
      }
    )
  }
}
