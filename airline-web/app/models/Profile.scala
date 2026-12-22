package models

import com.patson.model.Airport

/** What a new airline starts with. Everything beyond the first aircraft is meant to be financed */
case class Profile(airport : Airport) {
  val cash : Long = Profile.BASE_CAPITAL + airport.rating.overallDifficulty * Profile.BONUS_PER_DIFFICULTY_POINT
}

object Profile {
  val BASE_CAPITAL = 20_000_000L
  /** difficulty runs from 0 to 100, so the hardest airports start with twice the base */
  val BONUS_PER_DIFFICULTY_POINT = 200_000L
}
