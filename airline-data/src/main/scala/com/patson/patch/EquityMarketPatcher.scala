package com.patson.patch

import com.patson.data.Meta

object EquityMarketPatcher extends App {
  val connection = Meta.getConnection(false)
  try {
    Meta.createEquityMarketTables(connection)
    Meta.addEquityFinancingCashFlowColumn(connection)
    Meta.addEquityTickerColumn(connection)
    Meta.addEquityValuationHistoryColumns(connection)
  } finally {
    connection.close()
    Meta.dataSource.close()
  }
}
