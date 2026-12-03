package dev.octoshrimpy.quik.feature.compose

import dagger.Binds
import dagger.Module

@Module(includes = [ComposeActivityModule::class])
abstract class BubbleActivityModule {

    @Binds
    abstract fun compose(activity: BubbleActivity): ComposeActivity
}
