package io.github.mirageyep.personalagent

import androidx.activity.ComponentActivity
import dagger.hilt.android.AndroidEntryPoint

/** Empty Hilt-enabled host for Robolectric Compose tests of screens that use hiltViewModel(). Debug builds only. */
@AndroidEntryPoint
class HiltTestActivity : ComponentActivity()
