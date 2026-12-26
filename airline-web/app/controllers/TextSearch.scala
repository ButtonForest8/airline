package controllers

import java.text.Normalizer
import java.util.Locale

/**
  * Matches what a player types in a search box against names, ignoring case, accents and punctuation.
  * Words can be cut short, so "gard" and "oslo gard" both find "Oslo Gardermoen Airport".
  */
object TextSearch {
  /** A text to search in. A match on a field with a higher weight ranks higher */
  class Field private(private[TextSearch] val text : String, private[TextSearch] val weight : Int, private[TextSearch] val exactOnly : Boolean) {
    private[TextSearch] val words = text.split(' ').toList
  }

  object Field {
    def name(text : String, weight : Int) = new Field(normalize(text), weight, exactOnly = false)

    /** Something like an IATA code, which only matches when typed in full */
    def code(text : String, weight : Int) = new Field(normalize(text), weight, exactOnly = true)
  }

  private val EXACT = 4
  private val START = 3
  private val WITHIN = 2
  private val SCATTERED = 1

  //letters that do not decompose into a plain letter and an accent
  private val PLAIN_LETTERS = Map('ø' -> "o", 'æ' -> "ae", 'œ' -> "oe", 'ß' -> "ss", 'ł' -> "l", 'đ' -> "d", 'ð' -> "d", 'þ' -> "th", 'ı' -> "i")
  private val APOSTROPHES = "'’‘`´"

  /** "St. John's" -> "st johns", "Tromsø" -> "tromso" */
  def normalize(text : String) : String = {
    val result = new StringBuilder()
    Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).foreach { char =>
      if (PLAIN_LETTERS.contains(char)) {
        result.append(PLAIN_LETTERS(char))
      } else if (Character.isLetterOrDigit(char)) {
        result.append(char)
      } else if (Character.getType(char) != Character.NON_SPACING_MARK && !APOSTROPHES.contains(char)) {
        result.append(' ')
      }
    }
    result.toString.trim.replaceAll(" +", " ")
  }

  /**
    * @return how well the fields match, higher is better. None unless every word of the input is found
    */
  def score(input : String, fields : Seq[Field]) : Option[Int] = scoreNormalized(normalize(input), fields)

  private def scoreNormalized(query : String, fields : Seq[Field]) : Option[Int] = {
    if (query.isEmpty) {
      None
    } else {
      val phraseScores = fields.flatMap { field =>
        if (field.text == query) {
          Some(EXACT * field.weight)
        } else if (field.exactOnly) {
          None
        } else if (field.text.startsWith(query)) {
          Some(START * field.weight)
        } else if (field.text.contains(" " + query)) {
          Some(WITHIN * field.weight)
        } else {
          None
        }
      }
      if (phraseScores.nonEmpty) {
        Some(phraseScores.max)
      } else if (query.split(' ').forall(word => fields.exists(isWordIn(word, _)))) {
        Some(SCATTERED)
      } else {
        None
      }
    }
  }

  private def isWordIn(word : String, field : Field) = {
    if (field.exactOnly) field.text == word else field.words.exists(_.startsWith(word))
  }

  /**
    * @return the best matches with their scores, best first. Equal scores are ordered by the tie breaker, largest first
    */
  def search[T, O : Ordering](input : String, entries : Iterable[T], limit : Int)(fields : T => Seq[Field])(tieBreaker : T => O) : List[(T, Int)] = {
    val query = normalize(input)
    entries.iterator.flatMap(entry => scoreNormalized(query, fields(entry)).map((entry, _))).toList
      .sortBy { case (entry, score) => (score, tieBreaker(entry)) }(Ordering[(Int, O)].reverse)
      .take(limit)
  }
}
