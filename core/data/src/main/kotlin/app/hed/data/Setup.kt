package app.hed.data

/** What is worth setting up once there is something to lose and to read. */
enum class Setup { TEXT, BACKUP, BUTTON }

/** The steps in their order, and whether each is done. Either of the buttons outside the app is enough. */
fun setup(text: Boolean, backup: Boolean, widget: Boolean, tile: Boolean): Map<Setup, Boolean> = mapOf(Setup.TEXT to text, Setup.BACKUP to backup, Setup.BUTTON to (widget || tile))

/** Not before the first recording, not after the owner closed it, and not when nothing is left to do. */
fun offered(recorded: Boolean, closed: Boolean, steps: Map<Setup, Boolean>) = recorded && !closed && steps.values.any { !it }
