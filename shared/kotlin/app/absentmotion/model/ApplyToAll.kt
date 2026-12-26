package app.absentmotion.model

/** Visual clips other than [sourceId] that a batch action may change; locked ones are left alone. */
internal fun Scene.batchTargets(sourceId: Long): List<Layer> =
    layers.filter { it.id != sourceId && it.takesEffects && it.mediaFill != null && !it.hidden && it.node["lock"] == null }

/** Adds the effects of one clip to every other clip that does not already have them. */
internal fun Scene.withEffectsOnAll(sourceId: Long): Scene {
    val effects = layer(sourceId)?.effects?.filter { it["gen"] == null }.orEmpty()
    return batchTargets(sourceId).fold(this) { scene, target ->
        scene.update(target.id) { clip -> effects.fold(clip) { next, effect -> if (effect in next.effects) next else next.addEffect(effect) } }
    }
}

/** Gives every other clip the in and out animations of one clip. Transitions are not touched. */
internal fun Scene.withAnimationOnAll(sourceId: Long): Scene {
    val source = layer(sourceId) ?: return this
    return listOf(MotionSlot.In, MotionSlot.Out).fold(this) { start, slot ->
        val record = source.motion(slot)?.takeIf { !it.transition } ?: return@fold start
        start.batchTargets(sourceId).filter { it.motion(slot)?.transition != true }
            .fold(start) { scene, target -> scene.withAnimation(target.id, slot, record.id, record.ms) }
    }
}
