package controllers

import com.patson.data.InsolvencySource
import com.patson.model.{Airline, AllianceRole}
import com.patson.util.AllianceCache
import models.{PendingAction, PendingActionCategory}

import scala.collection.mutable.ListBuffer

object PendingActionUtil {
  def getPendingActions(airline : Airline) : List[PendingAction] = {
    val result = ListBuffer[PendingAction]() //sorted by precedence, first one has higher precedence for now
    result.appendAll(getAlliancePendingActions(airline))
    result.appendAll(getInsolvencyPendingActions(airline))
    result.toList
  }

  private def getInsolvencyPendingActions(airline : Airline) : Option[PendingAction] =
    if (InsolvencySource.isProtected(airline.id)) Some(PendingAction(airline, PendingActionCategory.BANKRUPTCY_PROTECTION))
    else if (InsolvencySource.loadArrears(airline.id).nonEmpty) Some(PendingAction(airline, PendingActionCategory.PAYMENTS_OVERDUE))
    else None

  private def getAlliancePendingActions(airline : Airline) = {
    val actions = ListBuffer[PendingAction]()
    airline.getAllianceId().foreach {
      allianceId => AllianceCache.getAlliance(allianceId).foreach {
        alliance => {
          val isAdminOption = alliance.members.find(_.airline.id == airline.id).map(thisAirlineMember => AllianceRole.isAdmin(thisAirlineMember.role))
          if (isAdminOption.getOrElse(false)) {
            if (alliance.members.find(_.role == AllianceRole.APPLICANT).isDefined) {
              actions.append(PendingAction(airline, PendingActionCategory.ALLIANCE_PENDING_APPLICATION))
            }
          }
        }
      }
    }
    actions.toList
  }


}
