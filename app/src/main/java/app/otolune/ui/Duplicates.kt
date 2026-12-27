package app.otolune.ui

/** 플레이리스트에 여러 번 담긴 곡. 가장 먼저 담긴 kept 를 남기고 extras 를 뺀다. */
data class DuplicateGroup(val kept: Slot, val extras: List<Slot>)

/** 기기에 있는 곡은 Spotify 에 다시 넣을 수 없어 건너뛴다. */
fun duplicatesOf(slots: List<Slot>): List<DuplicateGroup> = slots
    .filter { it.track?.isLocal == false }
    .groupBy { it.track?.songKey }.values
    .flatMap(::sameSongs)
    .filter { it.extras.isNotEmpty() }

/** 제목과 가수가 같아도 길이가 다르면 나눈다. */
private fun sameSongs(slots: List<Slot>): List<DuplicateGroup> = slots.fold(emptyList()) { groups, slot ->
    val track = slot.track ?: return@fold groups
    val index = groups.indexOfFirst { it.kept.track?.isSameSong(track) == true }
    if (index < 0) return@fold groups + DuplicateGroup(slot, emptyList())
    groups.mapIndexed { i, group -> if (i == index) group.copy(extras = group.extras + slot) else group }
}

/** Spotify 는 주소가 같은 곡을 모두 빼므로, 남길 곡의 주소까지 빠지면 제자리에 다시 넣는다. */
class CleanupPlan(val removed: List<String>, val restored: List<Restored>) {
    /** position 은 앞의 단계를 모두 마친 목록에서 센 자리고, extras 는 줄어드는 자리의 수다. */
    data class Restored(val position: Int, val uri: String, val name: String, val extras: Int)
}

fun cleanupPlan(slots: List<Slot>, groups: List<DuplicateGroup>): CleanupPlan {
    val keptUris = groups.mapNotNull { it.kept.track?.uri }.toSet()
    val removed = groups.flatMap { it.extras }.mapNotNull { it.track?.uri }.distinct().filterNot { it in keptUris }
    val extras = groups.flatMap { it.extras }.map { it.id }.toSet()
    val left = slots.filterNot { it.track?.uri in removed }
    val repeated = left.filter { it.id in extras }.mapNotNull { it.track?.uri }.groupingBy { it }.eachCount()
    // 앞에서부터 하나씩 정리한다. 남길 곡이 늘 먼저 나오므로, 차례가 되었을 때 그 앞에는 중복이 없다.
    val restored = left.filter { it.id !in extras }.mapIndexedNotNull { index, slot ->
        slot.track?.let { track -> repeated[track.uri]?.let { CleanupPlan.Restored(index, track.uri, track.name, it) } }
    }
    return CleanupPlan(removed, restored)
}
