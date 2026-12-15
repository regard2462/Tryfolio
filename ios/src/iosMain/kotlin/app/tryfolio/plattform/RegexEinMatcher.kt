package app.tryfolio.plattform

// Auf iOS gibt es das Speicherproblem der Android-Matcher nicht: einfach Regex.findAll.
fun regexFindAllEinMatcher(re: Regex, text: CharSequence, startIndex: Int): Sequence<MatchResult> = re.findAll(text, startIndex)
