package com.patson.patch

import com.patson.data.Meta

object CorporateBondPatcher extends App {
  val connection = Meta.getConnection(false)
  try {
    Meta.createCorporateBond(connection)
    Meta.updateLoanInterestRatePrecision(connection)
    Meta.addBondFinancingCashFlowColumn(connection)
    Meta.addCorporateBondAutoRenewColumn(connection)
  } finally {
    connection.close()
    Meta.dataSource.close()
  }
}
