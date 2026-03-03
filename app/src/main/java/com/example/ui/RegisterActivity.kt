package com.example.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.webrtc.R
import com.google.firebase.database.FirebaseDatabase

class RegisterActivity : AppCompatActivity() {

    private lateinit var etName: EditText
    private lateinit var etPhone: EditText
    private lateinit var btnRegister: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_register)

        // Edge to edge padding
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        etName = findViewById(R.id.etName)
        etPhone = findViewById(R.id.etPhone)
        btnRegister = findViewById(R.id.btnRegister)

        btnRegister.setOnClickListener {
            val name = etName.text.toString().trim()
            val phone = etPhone.text.toString().trim()

            if (name.isEmpty() || phone.isEmpty()) {
                Toast.makeText(this, "Lütfen tüm alanları doldurun!", Toast.LENGTH_SHORT).show()
            } else {
                registerUser(name, phone)
            }
        }
    }

    private fun registerUser(name: String, phone: String) {
        val database = FirebaseDatabase.getInstance()
        val usersRef = database.getReference("users")

        // Kullanıcı ID olarak telefon numarasını kullanabiliriz
        val userId = phone.replace("[^\\d]".toRegex(), "") // sadece rakamları al
        val user = com.example.webrtc.data.User(id = userId, name = name, phone = phone)

        usersRef.child(userId).setValue(user)
            .addOnSuccessListener {
                // Kullanıcı bilgilerini SharedPreferences'a kaydet
                val sharedPreferences = getSharedPreferences("WebRTCPrefs", MODE_PRIVATE)
                sharedPreferences.edit().apply {
                    putBoolean("isLoggedIn", true)
                    putString("userId", userId)
                    putString("userName", name)
                    putString("userPhone", phone)
                    apply()
                }
                
                Toast.makeText(this, "Kayıt başarılı!", Toast.LENGTH_SHORT).show()
                // UsersActivity'ye geçiş
                val intent = Intent(this, UsersActivity::class.java)
                startActivity(intent)
                finish()
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Kayıt başarısız: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }
}
