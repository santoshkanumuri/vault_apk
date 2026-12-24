package com.privatevault.wear

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.privatevault.app.watch.WatchLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** What the watch tells its phone: which copy it has, and to open Nuvori there. */
internal object PhoneLink {
    /**
     * Tells the phone which copy this watch has ([com.privatevault.app.watch.WatchAck]). The Data Layer sends an item
     * only when it changed, so this costs nothing when the phone knows already. A watch that was never connected says
     * nothing. Call it off the main thread.
     */
    fun confirm(context: Context) {
        val ack = WatchStore.get(context).ack() ?: return
        runCatching {
            Tasks.await(Wearable.getDataClient(context).putDataItem(
                PutDataRequest.create(WatchLink.ACK_PATH).setData(ack.encode()).setUrgent()), 10, TimeUnit.SECONDS)
        }
    }

    /** Whether the paired phone is connected now, or any phone for a pairing that doesn't name one. Null when unknown. */
    fun isNear(context: Context, paired: String?): Boolean? = runCatching {
        Tasks.await(Wearable.getNodeClient(context).connectedNodes, 5, TimeUnit.SECONDS).any { paired == null || it.id == paired }
    }.getOrNull()

    /**
     * Opens Nuvori on the phone, on its Watch page when [toConnect]. The link only opens the app: a locked vault still
     * asks for its password. Returns whether the phone took it.
     */
    suspend fun open(context: Context, paired: String?, toConnect: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(if (toConnect) "nuvori://watch" else "nuvori://open"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                // Both apps share one package name. Another app on the phone that claims these links isn't asked.
                .setPackage(context.packageName)
            RemoteActivityHelper(context).startRemoteActivity(intent, paired).get(10, TimeUnit.SECONDS)
        }.isSuccess
    }
}
