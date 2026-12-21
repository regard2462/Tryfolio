package app.tryfolio.plattform

// On iOS the memory problem of the Android matchers does not exist: simply Regex.findAll.
fun regexFindAllSingleMatcher(re: Regex, text: CharSequence, startIndex: Int): Sequence<MatchResult> = re.findAll(text, startIndex)
