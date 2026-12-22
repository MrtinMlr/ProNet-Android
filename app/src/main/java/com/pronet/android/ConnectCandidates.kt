package com.pronet.android

/**
 * Candidate selection for one connect press. Pure and unit-tested:
 * connecting must NEVER wait for a ping sweep of the whole list
 * (a subscription can hold 851 servers). Order uses only cached
 * ping/health: tapped server first, then the selected server shown
 * on Home, then best-known ping. At most [MAX_ATTEMPTS] candidates
 * are tried per press; ping refresh happens in the background after.
 */
object ConnectCandidates {
    const val MAX_ATTEMPTS = 5
    const val OVERALL_TIMEOUT_MS = 45_000L

    fun select(
        configs: List<ServerConfig>,
        preferredId: String?,
        selectedId: String?,
        smartFast: Boolean,
        wireguardOnly: Boolean,
        quarantinedIds: Set<String> = emptySet(),
    ): List<ServerConfig> {
        var list = configs.filter { it.link.isNotBlank() }
        if (wireguardOnly) list = list.filter { it.protocol == "WireGuard" }
        if (list.isEmpty()) return emptyList()
        val sorted = list.sortedWith(
            compareBy<ServerConfig> { it.pingMs ?: Long.MAX_VALUE }
                .thenByDescending { it.healthScore }
                .thenByDescending { it.lastUsedAt }
        )
        val head = listOfNotNull(
            list.firstOrNull { it.id == preferredId },
            // The server shown/selected on Home is what the user expects
            // the button to connect; smart ordering fills failover after it.
            list.firstOrNull { it.id == selectedId },
        ).distinctBy { it.id }
        val rest = sorted.filter { it.id !in quarantinedIds }
        return (head + rest.filter { c -> head.none { it.id == c.id } })
            .take(MAX_ATTEMPTS)
    }
}
