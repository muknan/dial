package app.dial.tv.device

/** What a key means, whichever remote or keyboard it came from. Each device maps its own keys to these. */
enum class Press { UP, DOWN, LEFT, RIGHT, OK, MENU, INFO, CHANNEL_UP, CHANNEL_DOWN, LAST_CHANNEL, PLAY_PAUSE, PLAY, PAUSE, STOP, FORWARD, REWIND, NEXT, PREVIOUS, DIGIT, ERASE, MUTE, WIDE, OTHER }

/** How the viewer points at things. The screens are the same; words and a few controls follow this. */
enum class Hands { REMOTE, MOUSE, TOUCH }
