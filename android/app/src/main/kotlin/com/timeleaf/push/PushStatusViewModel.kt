package com.timeleaf.push

import android.app.Activity
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class PushStatusViewModel @Inject constructor(
    private val pushRegistration: PushRegistration,
) : ViewModel() {

    val status: StateFlow<PushRegistration.Status> = pushRegistration.statusFlow

    fun register(activity: Activity) {
        // If a distributor is saved, just re-register. Otherwise, pick one.
        if (pushRegistration.currentDistributor() != null) {
            pushRegistration.ensureRegistered()
        } else {
            pushRegistration.pickDistributor(activity)
        }
    }

    fun changeDistributor(activity: Activity) {
        pushRegistration.pickDistributor(activity)
    }
}
