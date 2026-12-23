package app.dial.tv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarViewDay
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.SpaceBar

/** One icon per meaning, used the same everywhere. */
object Icons2 {
    private val i = Icons.Rounded
    val Home = i.Home; val Live = i.LiveTv; val Guide = i.CalendarViewDay; val Movies = i.Movie; val Shows = i.VideoLibrary; val Search = i.Search; val Settings = i.Settings
    val Star = i.Star; val StarOff = i.StarOutline; val Move = i.SwapVert; val Streams = i.Layers; val Restart = i.Replay; val Hide = i.VisibilityOff
    val Play = i.PlayArrow; val Pause = i.Pause; val Bell = i.Notifications; val Sound = i.Audiotrack; val Captions = i.ClosedCaption; val Picture = i.AspectRatio
    val Sleep = i.Bedtime; val Info = i.Info; val Last = i.History; val Next = i.SkipNext; val Previous = i.SkipPrevious; val Check = i.Check; val Mic = i.Mic
    val Trailer = i.Theaters; val Speed = i.FastForward; @Suppress("DEPRECATION") val Delete = i.Backspace; val Space = i.SpaceBar; val Fix = i.Healing; val Remote = i.SettingsRemote
    val Back = Icons.AutoMirrored.Rounded.ArrowBack; val Close = i.Close; val Loud = Icons.AutoMirrored.Rounded.VolumeUp; val Mute = Icons.AutoMirrored.Rounded.VolumeOff
    val Wide = i.Fullscreen; val Narrow = i.FullscreenExit; val Earlier = i.ChevronLeft; val Later = i.ChevronRight
}
