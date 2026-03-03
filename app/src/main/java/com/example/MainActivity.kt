package com.example.webrtc

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.ui.CallActivity
import com.example.ui.RegisterActivity
import com.example.ui.UsersActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Kullanıcı zaten kayıtlı mı kontrol et
        val sharedPreferences = getSharedPreferences("WebRTCPrefs", MODE_PRIVATE)
        val isLoggedIn = sharedPreferences.getBoolean("isLoggedIn", false)
        val userId = sharedPreferences.getString("userId", "")
        
        android.util.Log.d("MainActivity", "onCreate() - isLoggedIn: $isLoggedIn, userId: $userId")
        
        if (isLoggedIn && !userId.isNullOrEmpty()) {
            // Kullanıcı kayıtlı, direkt UsersActivity'ye git
            android.util.Log.d("MainActivity", "Kullanıcı kayıtlı, UsersActivity'ye gidiliyor")
            try {
                val intent = Intent(this, UsersActivity::class.java)
                startActivity(intent)
                finish()
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "UsersActivity başlatma hatası: ${e.message}", e)
                android.widget.Toast.makeText(this, "Hata: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
            return
        } else {
            android.util.Log.d("MainActivity", "Kullanıcı kayıtlı değil, normal akış")
        }

        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        // Sistem bar padding
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // Buton referansı
        val btnStartCall = findViewById<Button>(R.id.btnStartCall)

        // Tıklama olayı → RegisterActivity aç
        btnStartCall.setOnClickListener {
            val intent = Intent(this, RegisterActivity::class.java)
            startActivity(intent)
        }
    }
}