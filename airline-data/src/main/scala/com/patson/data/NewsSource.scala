package com.patson.data

import com.patson.data.Constants._
import com.patson.model.news.{News, NewsCategory}

import java.sql.{PreparedStatement, Types}
import scala.collection.mutable.ListBuffer

object NewsSource {
  Meta.economySchema

  private def execute[T](query: String)(body: PreparedStatement => T): T = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(query)
      try body(statement) finally statement.close()
    } finally {
      connection.close()
    }
  }

  /** newest first */
  def load(fromCycle: Int, toCycle: Int): List[News] =
    execute(s"SELECT * FROM $NEWS_TABLE WHERE cycle >= ? AND cycle <= ? ORDER BY cycle DESC, id DESC") { statement =>
      statement.setInt(1, fromCycle)
      statement.setInt(2, toCycle)
      val resultSet = statement.executeQuery()
      val result = ListBuffer[News]()
      while (resultSet.next()) {
        val airlineId = resultSet.getInt("airline")
        val hasAirline = !resultSet.wasNull()
        result += News(resultSet.getInt("cycle"), NewsCategory.withName(resultSet.getString("category")), resultSet.getString("headline"),
          resultSet.getString("source"), Option(resultSet.getString("detail")), Option.when(hasAirline)(airlineId), resultSet.getInt("id"))
      }
      result.toList
    }

  def save(news: List[News]): Unit =
    execute(s"INSERT INTO $NEWS_TABLE(cycle, category, headline, detail, source, airline) VALUES(?, ?, ?, ?, ?, ?)") { statement =>
      news.foreach { item =>
        statement.setInt(1, item.cycle)
        statement.setString(2, item.category.toString)
        statement.setString(3, item.headline)
        statement.setString(4, item.detail.orNull)
        statement.setString(5, item.source)
        item.airlineId match {
          case Some(airlineId) => statement.setInt(6, airlineId)
          case None => statement.setNull(6, Types.INTEGER)
        }
        statement.executeUpdate()
      }
    }

  def deleteBefore(cycle: Int): Unit =
    execute(s"DELETE FROM $NEWS_TABLE WHERE cycle < ?") { statement =>
      statement.setInt(1, cycle)
      statement.executeUpdate()
    }
}
