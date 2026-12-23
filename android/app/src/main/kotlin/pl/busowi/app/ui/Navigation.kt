package pl.busowi.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import pl.busowi.core.navigation.Screen

class Navigator(initial: List<Screen>) {
    val stack = mutableStateListOf<Screen>().apply { addAll(initial) }

    val top: Screen? get() = stack.lastOrNull()

    fun push(screen: Screen) {
        if (stack.lastOrNull() != screen) stack.add(screen)
    }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun clear() = stack.clear()

    companion object {
        val saver: Saver<Navigator, List<String>> = Saver(
            save = { navigator -> navigator.stack.map { it.encode() } },
            restore = { saved -> Navigator(saved.mapNotNull(Screen::decode)) },
        )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.saver) { Navigator(emptyList()) }
