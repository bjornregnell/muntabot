package shared

import scala.scalajs.js.URIUtils.decodeURIComponent

/** Builds robust links into compendium.pdf.
  *
  * `#nameddest=` is unreliable across browsers (Firefox/pdf.js and Safari often
  * ignore it), so we link via `#page=<physicalPage>` (works everywhere), using
  * the generated `headings` table (see FindHeadings.scala). The link text shows
  * "number heading (s. printedPage)".
  *
  * Headings are always looked up by their SWEDISH text (the data and the concept
  * maps are keyed that way). In English mode the link opens compendium-en.pdf
  * and takes its pages from `headingsEn`, joined to `headings` by ROW POSITION:
  * both tables are the PDF bookmarks in document order, so row i is the same
  * section in both editions. (Joining on section number does not work: the
  * English numbers have duplicates and a few extraction glitches; 968 of 977
  * rows agree, and in the rest the titles still correspond.) The section number
  * shown is the Swedish one for the same reason. If the two tables differ in
  * length the join cannot be trusted, and English mode falls back to the Swedish
  * PDF. The shown heading text is translated via headingTranslateSvEn, and
  * concept lookups use the English keys (conceptHeadingEn).
  */
object Compendium:

  /** Hosted on GitHub Pages, NOT fileadmin (VPN-only since 2026-12) and NOT a GitHub release
    * asset: a release asset is served as a download (application/octet-stream), so the
    * browser saves the file and the `#page=` jump is lost. Pages serves application/pdf
    * inline. These copies must carry the same pagination as `headings` and `headingsEn`
    * (introprog publish.sh copies the PDFs, syncMuntabot the tables). */
  val baseSv = "https://lunduniversity.github.io/pgk/compendium.pdf"
  val baseEn = "https://lunduniversity.github.io/pgk/compendium-en.pdf"

  val svRows: Vector[(String, String, Int, Int)] = headings.toVector
  val enRows: Vector[(String, String, Int, Int)] = headingsEn.toVector

  /** True when the English table can be joined to the Swedish one row by row. */
  val enAligned: Boolean = enRows.size == svRows.size

  /** Link into the English edition? Only in English mode and only if the join holds. */
  def useEn: Boolean = Lang.isEn && enAligned

  def base: String = if useEn then baseEn else baseSv

  /** Swedish heading -> its row in `headings`. For a non-unique heading we keep
    * the FIRST occurrence — the body section rather than a later repeat. */
  lazy val rowOf: Map[String, Int] =
    svRows.zipWithIndex.reverse.map((row, i) => row._1 -> i).toMap

  /** heading -> (sectionNumber, printedPage, physicalPage) in the edition that
    * `base` points at: the Swedish number, the pages of the linked PDF. */
  def infoOf(svHeading: String): Option[(String, Int, Int)] =
    rowOf.get(svHeading).map: i =>
      val (_, svNumber, svPrinted, svPhysical) = svRows(i)
      if !useEn then (svNumber, svPrinted, svPhysical)
      else
        val (_, enNumber, enPrinted, enPhysical) = enRows(i)
        // The physical page is the PDF bookmark's and always right. The printed page comes
        // from the .toc entry with the same section number, so where the English number is
        // a glitch it is wrong too: shift the Swedish printed page by the page difference.
        val printed =
          if enNumber == svNumber then enPrinted else svPrinted + (enPhysical - svPhysical)
        (svNumber, printed, enPhysical)

  /** English display title for a Swedish heading (falls back to the Swedish). */
  def shownHeading(svHeading: String): String =
    if Lang.isEn then headingTranslateSvEn.getOrElse(svHeading, svHeading) else svHeading

  /** Robust `#page=` href + "number heading (s./p. page)" text for a known
    * (Swedish) heading; the heading text is shown translated in English mode. */
  def linkForHeading(svHeading: String): Option[(String, String)] =
    infoOf(svHeading).map: (number, printed, physical) =>
      val numberPrefix = if number.nonEmpty then s"$number " else ""
      (s"$base#page=$physical",
       s"$numberPrefix${shownHeading(svHeading)} (${Texts.current.pageAbbrev} $printed)")

  /** Convert a data `...#nameddest=<heading>` url to a robust #page link + text.
    * Falls back to the given url if the heading is unknown. (Used by Code tasks.) */
  def link(nameddestUrl: String): (String, String) =
    val marker = "#nameddest="
    val i = nameddestUrl.indexOf(marker)
    if i < 0 then (nameddestUrl, Texts.current.showInfo)
    else
      val heading = decodeURIComponent(nameddestUrl.substring(i + marker.length))
      linkForHeading(heading).getOrElse(
        (nameddestUrl, s"${shownHeading(heading)}${Texts.current.showInBookSuffix}")
      )

  /** Lookup key for a Concepts term / Contrasts pair (matches conceptHeading keys). */
  def conceptKey(q: String | (String, String)): String =
    q match
      case (a, b)    => a.replace("`", "").trim + " | " + b.replace("`", "").trim
      case s: String => s.replace("`", "").trim

  /** Robust compendium link for a Förklara/Jämför-koncept question, if mapped
    * (most relevant heading in the concept's own chapter; see conceptHeading). */
  def linkForConcept(q: String | (String, String)): Option[(String, String)] =
    val map = if Lang.isEn then conceptHeadingEn else conceptHeading
    map.get(conceptKey(q)).flatMap(linkForHeading)
