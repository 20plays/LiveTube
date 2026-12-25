package com.livetube.player

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import com.livetube.player.data.Repo
import com.livetube.player.extractor.Yt
import com.livetube.player.util.Prefs

class App : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Yt.init()
        Repo.init(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).crossfade(true).build()
}
