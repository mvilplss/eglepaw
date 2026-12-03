package com.eglepaw.app.service

import com.eglepaw.app.events.EventHub
import com.eglepaw.app.events.model.PortalEvent

class ReverseDeviceEventRelay(
    private val senderProvider: () -> ((String) -> Boolean)?,
) {
    private val eventListener: (PortalEvent) -> Unit = event@{ event ->
        val sender = senderProvider() ?: return@event
        sender(event.toReverseNotificationJson())
    }

    fun start() {
        EventHub.subscribe(eventListener)
    }

    fun stop() {
        EventHub.unsubscribe(eventListener)
    }
}
