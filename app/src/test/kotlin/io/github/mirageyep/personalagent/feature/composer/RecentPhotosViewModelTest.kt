package io.github.mirageyep.personalagent.feature.composer

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import io.github.mirageyep.personalagent.testing.FakeRecentPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecentPhotosViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val phone = FakeRecentPhotos()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `pictures are read only when the panel opens, and the old ones stay until the new list is there`() =
        runTest(dispatcher) {
            val vm = RecentPhotosViewModel(phone)
            runCurrent()
            assertThat(phone.asked).isEmpty()

            phone.access = PhotoAccess.SOME
            phone.photos = List(40) { RecentPhoto("content://media/$it", it.toLong()) }
            vm.refresh()
            // Not read yet: placeholders, and not the card that asks for access.
            assertThat(vm.state.value).isEqualTo(RecentPhotosUi(PhotoAccess.SOME, null))
            runCurrent()
            assertThat(vm.state.value.photos).hasSize(30)

            phone.photos = listOf(RecentPhoto("content://media/new", 99))
            vm.refresh()
            assertThat(vm.state.value.photos).hasSize(30)
            runCurrent()
            assertThat(vm.state.value.photos).containsExactly(RecentPhoto("content://media/new", 99))

            // Taken back in Android's settings: nothing of them stays.
            phone.access = PhotoAccess.NONE
            vm.refresh()
            assertThat(vm.state.value).isEqualTo(RecentPhotosUi(PhotoAccess.NONE, null))
        }
}
