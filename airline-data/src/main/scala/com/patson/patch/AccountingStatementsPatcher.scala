package com.patson.patch

import com.patson.data.Meta

object AccountingStatementsPatcher extends App {
  val connection = Meta.getConnection(false)
  try {
    Meta.addLoanFinancingCashFlowColumn(connection)
    Meta.addFuelHedgeCostIncomeColumn(connection)
    Meta.addIncomeTaxColumns(connection)
    Meta.createAirlineTaxTable(connection)
    Meta.createBalanceSheetTable(connection)
  } finally {
    connection.close()
    Meta.dataSource.close()
  }
}
