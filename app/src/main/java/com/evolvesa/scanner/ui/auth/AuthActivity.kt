package com.evolvesa.scanner.ui.auth

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.evolvesa.scanner.databinding.ActivityAuthBinding
import com.evolvesa.scanner.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class AuthActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAuthBinding
    private val viewModel: AuthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAuthBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.buttonLogin.setOnClickListener {
            val username = binding.editTextUsername.text.toString()
            val password = binding.editTextPassword.text.toString()
            viewModel.login(username, password)
        }

        observeViewModel()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.Initial -> {
                            binding.buttonLogin.isEnabled = true
                            binding.progressBar.visibility = android.view.View.GONE
                        }
                        is AuthState.Loading -> {
                            binding.buttonLogin.isEnabled = false
                            binding.progressBar.visibility = android.view.View.VISIBLE
                        }
                        is AuthState.Success -> {
                            startActivity(Intent(this@AuthActivity, MainActivity::class.java))
                            finish()
                        }
                        is AuthState.Error -> {
                            binding.buttonLogin.isEnabled = true
                            binding.progressBar.visibility = android.view.View.GONE
                            binding.textViewError.text = state.message
                            binding.textViewError.visibility = android.view.View.VISIBLE
                        }
                    }
                }
            }
        }
    }
}
