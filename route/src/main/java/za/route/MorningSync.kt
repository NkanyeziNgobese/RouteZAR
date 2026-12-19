package za.route

/**
 * The prototype slot-based Firebase publisher is retired at cutover (RZ-ROUTE-014).
 *
 * No code in this module signs in to Firebase, reads Route state to publish it or writes a receipt. A
 * morning receipt will only exist through the selective, versioned contract (RZ-ROUTE-020 to 024) after an
 * explicit binding. The bridge fixtures under `route/bridge` are preserved unchanged as prototype evidence.
 */
internal object MorningSync {
    const val STATUS = "Local only · AlgoRecall is not connected"
}
