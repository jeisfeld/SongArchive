package de.jeisfeld.songarchive.ui.favoritelists

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class FavoriteListLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.data
        if (intent.action == Intent.ACTION_VIEW && link?.scheme == "songarchive" &&
            link.host == "favorites" && link.path == "/import"
        ) {
            startActivity(Intent(this, FavoriteListImportActivity::class.java).setData(link))
        }
        finish()
    }
}
