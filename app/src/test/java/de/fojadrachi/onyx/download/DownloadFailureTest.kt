package de.fojadrachi.onyx.download

import de.fojadrachi.onyx.download.DownloadWorker.Failure
import de.fojadrachi.onyx.innertube.InnerTubeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFailureTest {
    @Test
    fun offlineIsNotAnError() {
        assertEquals(Failure.Offline, DownloadWorker.classify(java.net.UnknownHostException("Unable to resolve host \"youtubei.googleapis.com\"")))
        assertEquals(Failure.Offline, DownloadWorker.classify(InnerTubeException("v: Unable to resolve host \"youtubei.googleapis.com\": No address associated with hostname")))
    }

    @Test
    fun permanentErrorsAreNotRetried() {
        for (m in listOf(
            "v: Dieses Video ist eventuell für einige Nutzer unangemessen.",
            "v: Dieses Video ist nur für Abonnenten von Music Premium verfügbar",
            "v: Bitte melde dich an.",
        )) assertTrue(m, DownloadWorker.classify(InnerTubeException(m)) is Failure.Permanent)
    }

    @Test
    fun otherErrorsStayRetryable() {
        assertEquals(Failure.Other, DownloadWorker.classify(IllegalStateException("Download fehlgeschlagen (HTTP 500)")))
    }
}
