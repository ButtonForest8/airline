package com.patson.patch

import com.patson.data.Constants.ALLIANCE_TABLE
import com.patson.data.Meta

object AllianceSchemaPatcher extends App {
  val connection = Meta.getConnection(false)
  try {
    if (!Meta.isTableExist(connection, ALLIANCE_TABLE)) {
      throw new IllegalStateException("The alliance table is missing; initialize the database before applying this patch.")
    }
    Meta.createAllianceMissionTables(connection)
    val missingTables = Meta.missingAllianceSimulationTables(connection)
    if (missingTables.nonEmpty) {
      throw new IllegalStateException(s"Alliance simulation schema is still missing: ${missingTables.mkString(", ")}")
    }
    println("Alliance simulation tables are ready.")
  } finally {
    connection.close()
    Meta.dataSource.close()
  }
}
