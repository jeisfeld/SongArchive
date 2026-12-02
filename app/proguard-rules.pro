# These types can be named in Android intent extras created by an older release.
-keepnames class de.jeisfeld.songarchive.db.Song
-keepnames class de.jeisfeld.songarchive.db.Meaning
-keepnames class de.jeisfeld.songarchive.network.DisplayStyle
-keepnames class de.jeisfeld.songarchive.network.PeerConnectionAction

# Excluding graphics-path's JNI library is safe only while its code is unreachable.
# Allow dead classes to be removed, but prevent inlining from hiding a reachable use.
-keep,allowshrinking class androidx.graphics.path.** { *; }
-checkdiscard class androidx.graphics.path.**
