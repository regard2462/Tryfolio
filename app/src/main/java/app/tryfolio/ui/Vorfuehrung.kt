package app.tryfolio.ui

// Only for taking the manual photos: the test sets the switch before the start. As long as it is on, neither
// company and source logos nor person, market or other third-party images are loaded; letters,
// initials and neutral placeholders appear. In normal operation it stays off, there is no setting for it.
object Vorfuehrung {
    @Volatile var aktiv: Boolean = false
}
