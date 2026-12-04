package com.panasonicac.controlpro

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.data.AcRepository
import com.panasonicac.controlpro.data.settings.AppSettings
import com.panasonicac.controlpro.ui.AppNav
import com.panasonicac.controlpro.ui.AppTheme
import com.panasonicac.controlpro.ui.AppViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var repo: AcRepository
    private val vm: AppViewModel by viewModels()
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { repo.setForeground(true) }
            override fun onStop(owner: LifecycleOwner) { repo.setForeground(false) }
        })
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            val s by vm.settings.collectAsStateWithLifecycle(AppSettings())
            AppTheme(s.theme) { AppNav() }
        }
    }
}
