package cn.kindyear.kwatermarkcam.core.enterprise

/** Only the visible local copy may be removed. The upload queue has its own lifecycle. */
internal data class LocalPhotoPolicy(
    val enterpriseMode: Boolean,
    val authorized: Boolean,
    val canDeleteOwn: Boolean,
) {
    fun personalAllowed() = !enterpriseMode || (authorized && canDeleteOwn)

    fun enterpriseAllowed(synced: Boolean, permittedAtCapture: Boolean, sameOwner: Boolean) =
        authorized && canDeleteOwn && synced && permittedAtCapture && sameOwner
}
