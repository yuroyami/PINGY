package com.yuroyami.pingy.state

import com.yuroyami.pingy.probe.ProbeSettings
import kotlin.test.Test
import kotlin.test.assertEquals

/** The deck below a graph. */
class PanelSessionTest {

    private val session = PanelSession(FakeProbe("a.example", ProbeSettings(0, 32), active = true))

    @Test
    fun a_new_panel_shows_its_statistics() = assertEquals(Deck.STATISTICS, session.deck.value)

    @Test
    fun a_second_press_on_a_button_goes_back_to_the_statistics() {
        session.switchDeck(Deck.SETTINGS)
        assertEquals(Deck.SETTINGS, session.deck.value)
        session.switchDeck(Deck.SETTINGS)
        assertEquals(Deck.STATISTICS, session.deck.value)
    }

    @Test
    fun one_deck_replaces_the_other() {
        session.switchDeck(Deck.SETTINGS)
        session.switchDeck(Deck.SAMPLES)
        assertEquals(Deck.SAMPLES, session.deck.value)
    }

    @Test
    fun a_closed_deck_opens_with_what_it_showed() {
        session.switchDeck(Deck.SETTINGS)
        session.toggleDeck()
        assertEquals(Deck.CLOSED, session.deck.value)
        session.toggleDeck()
        assertEquals(Deck.SETTINGS, session.deck.value)
    }

    @Test
    fun a_button_opens_a_closed_deck() {
        session.toggleDeck()
        session.switchDeck(Deck.SAMPLES)
        assertEquals(Deck.SAMPLES, session.deck.value)
    }
}
