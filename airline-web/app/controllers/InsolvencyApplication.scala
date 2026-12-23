package controllers

import com.patson.InsolvencySimulation
import com.patson.data._
import com.patson.model.bank._
import controllers.AuthenticationObject.AuthenticatedAirline
import javax.inject.Inject
import play.api.data.{Form, Forms}
import play.api.libs.json._
import play.api.mvc._

class InsolvencyApplication @Inject()(cc: ControllerComponents) extends AbstractController(cc) {
  private val planForm = Form(
    Forms.mapping(
      "debtPercent" -> Forms.number(0, 100),
      "sharePercent" -> Forms.number(0, RestructuringPlan.MAX_SHARE_PERCENT),
      "termWeeks" -> Forms.number
    )(RestructuringPlan.apply)(RestructuringPlan.unapply)
  )

  def view(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    val cycle = CycleSource.loadCycle()
    val protection = InsolvencySource.loadProtection(airlineId).filter(_.isActive)
    val balance = AirlineSource.loadAirlineById(airlineId, false).map(_.getBalance()).getOrElse(0L)
    val arrears = InsolvencySource.loadArrears(airlineId)
    val leasedAirplaneIds = LeaseSource.loadByAirline(airlineId).keySet

    var result = Json.obj(
      "protected" -> protection.isDefined,
      "overdraft" -> Math.max(0L, -balance),
      "supplierCredit" -> Insolvency.supplierCredit(CreditSource.loadStanding(airlineId, cycle).profile.annualRevenue),
      "totalOverdue" -> arrears.map(_.amount).sum,
      "arrears" -> arrears.map(entry => arrearsJson(entry, protection.isDefined, cycle) +
        ("returned" -> JsBoolean(entry.kind == ArrearsKind.LEASE_CLAIM && !leasedAirplaneIds.contains(entry.reference)))),
      "weeksBetweenFilings" -> Insolvency.WEEKS_BETWEEN_FILINGS,
      "protectionWeeks" -> Insolvency.PROTECTION_WEEKS)
    if (protection.isEmpty) {
      InsolvencySimulation.filingRestriction(airlineId, cycle).foreach(reason => result = result + ("filingRejection" -> JsString(reason)))
    }
    protection.foreach { protection =>
      val situation = InsolvencySimulation.loadCase(airlineId, cycle)
      result = result ++ Json.obj(
        "involuntary" -> protection.involuntary,
        "weeksLeft" -> Math.max(0, protection.deadline - cycle),
        "claims" -> situation.claims.total,
        "liquidationProceeds" -> situation.liquidationProceeds,
        "weeklyCashFlow" -> situation.weeklyCashFlow,
        "terms" -> RestructuringPlan.TERMS,
        "maxSharePercent" -> RestructuringPlan.MAX_SHARE_PERCENT,
        "leases" -> leasesJson(airlineId))
      RestructuringPlan.suggest(situation).foreach { plan =>
        result = result + ("suggestion" -> Json.obj("debtPercent" -> plan.debtPercent, "sharePercent" -> plan.sharePercent, "termWeeks" -> plan.termWeeks))
      }
    }
    Ok(result)
  }

  private def arrearsJson(entry: Arrears, isProtected: Boolean, cycle: Int): JsObject = {
    val (consequence, limit) =
      if (entry.kind == ArrearsKind.LEASE) ("Airplane taken back", Insolvency.WEEKS_TO_REPOSSESSION)
      else ("Creditors go to court", Insolvency.WEEKS_TO_PETITION)
    val json = Json.obj("label" -> entry.label, "amount" -> entry.amount, "weeksOverdue" -> entry.weeksOverdue(cycle))
    if (isProtected && entry.kind != ArrearsKind.LEASE) json
    else json ++ Json.obj("consequence" -> consequence, "weeksLeft" -> Math.max(0, limit - entry.weeksOverdue(cycle)))
  }

  private def leasesJson(airlineId: Int): List[JsObject] =
    AirplaneSource.loadAirplanesByOwner(airlineId).filter(_.isLeased).sortBy(airplane => (airplane.model.name, airplane.id)).map { airplane =>
      val lease = airplane.lease.get
      Json.obj("airplaneId" -> airplane.id, "model" -> airplane.model.name, "weeklyRent" -> lease.weeklyRent,
        "remainingWeeks" -> lease.remainingPayments, "claim" -> Math.max(0L, lease.terminationFee - lease.deposit),
        "inUse" -> AirplaneSource.loadAirplaneLinkAssignmentsByAirplaneId(airplane.id).assignments.nonEmpty)
    }

  def file(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    InsolvencySimulation.synchronized {
      InsolvencySimulation.file(request.user, CycleSource.loadCycle(), involuntary = false) match {
        case Right(_) => Ok(Json.obj())
        case Left(reason) => BadRequest(Json.obj("error" -> reason))
      }
    }
  }

  def handBack(airlineId: Int, airplaneId: Int) = AuthenticatedAirline(airlineId) { request =>
    InsolvencySimulation.synchronized {
      InsolvencySimulation.handBack(airlineId, airplaneId, CycleSource.loadCycle()) match {
        case Right(_) => Ok(Json.obj())
        case Left(reason) => BadRequest(Json.obj("error" -> reason))
      }
    }
  }

  def previewPlan(airlineId: Int, debtPercent: Int, sharePercent: Int, termWeeks: Int) = AuthenticatedAirline(airlineId) { request =>
    if (!InsolvencySource.isProtected(airlineId)) BadRequest(Json.obj("error" -> "The airline is not under bankruptcy protection"))
    else if (!RestructuringPlan.TERMS.contains(termWeeks)) BadRequest(Json.obj("error" -> "Unknown term"))
    else {
      val outcome = RestructuringPlan.evaluate(RestructuringPlan(debtPercent, sharePercent, termWeeks),
        InsolvencySimulation.loadCase(airlineId, CycleSource.loadCycle()))
      Ok(Json.obj(
        "accepted" -> outcome.isAccepted,
        "objections" -> outcome.objections,
        "newDebt" -> outcome.newDebt,
        "weeklyPayments" -> outcome.weeklyPayments,
        "projectedCash" -> outcome.projectedCash,
        "equityValue" -> outcome.equityValue,
        "votes" -> outcome.votes.map(vote => Json.obj("name" -> vote.name, "claim" -> vote.claim, "inLiquidation" -> vote.inLiquidation,
          "newDebt" -> vote.newDebt, "shares" -> vote.shares, "accepts" -> vote.accepts))))
    }
  }

  def submitPlan(airlineId: Int) = AuthenticatedAirline(airlineId) { implicit request =>
    planForm.bindFromRequest().fold(
      _ => BadRequest(Json.obj("error" -> "This is not a valid plan")),
      plan => InsolvencySimulation.synchronized {
        InsolvencySimulation.emerge(request.user, plan, CycleSource.loadCycle()) match {
          case Right(_) => Ok(Json.obj())
          case Left(reason) => BadRequest(Json.obj("error" -> reason))
        }
      })
  }
}
