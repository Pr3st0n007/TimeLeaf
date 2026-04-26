package com.timeleaf.domain.usecase

import com.timeleaf.data.sync.MutationQueue
import javax.inject.Inject

class SyncUseCase @Inject constructor(
    private val mutationQueue: MutationQueue,
) {
    suspend operator fun invoke() {
        mutationQueue.flush()
    }
}
