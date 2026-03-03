package com.example.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.webrtc.MainActivity
import com.example.webrtc.R
import com.example.webrtc.data.User
import com.google.firebase.database.*

class UsersActivity : AppCompatActivity() {

    private lateinit var rvUsers: RecyclerView
    private lateinit var usersAdapter: UsersAdapter
    private lateinit var tvWelcome: TextView
    private lateinit var btnLogout: Button
    private val userList = mutableListOf<User>()
    private lateinit var database: DatabaseReference
    private lateinit var currentUserId: String
    private var incomingCallListener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_users)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // SharedPreferences'tan kullanıcı bilgilerini al
        val sharedPreferences = getSharedPreferences("WebRTCPrefs", MODE_PRIVATE)
        currentUserId = sharedPreferences.getString("userId", "") ?: ""
        val userName = sharedPreferences.getString("userName", "Kullanıcı") ?: "Kullanıcı"

        tvWelcome = findViewById(R.id.tvWelcome)
        btnLogout = findViewById(R.id.btnLogout)
        tvWelcome.text = "Hoşgeldiniz, $userName"

        rvUsers = findViewById(R.id.rvUsers)
        rvUsers.layoutManager = LinearLayoutManager(this)
        usersAdapter = UsersAdapter(userList) { user ->
            sendCallRequest(user)
        }
        rvUsers.adapter = usersAdapter

        btnLogout.setOnClickListener {
            logout()
        }

        database = FirebaseDatabase.getInstance().getReference()
        fetchUsers()
        listenIncomingCall()
    }
    
    override fun onResume() {
        super.onResume()
        // Activity'ye geri dönüldüğünde gelen çağrı dinleyicisini yeniden başlat
        if (incomingCallListener == null) {
            listenIncomingCall()
        }
    }

    private fun fetchUsers() {
        Log.d("UsersActivity", "fetchUsers başlatıldı, currentUserId: $currentUserId")
        database.child("users").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                userList.clear()
                Log.d("UsersActivity", "Firebase snapshot alındı, child sayısı: ${snapshot.childrenCount}")
                
                for (child in snapshot.children) {
                    val user = child.getValue(User::class.java)
                    if (user != null && user.id != currentUserId) {
                        userList.add(user)
                        Log.d("UsersActivity", "Kullanıcı eklendi: ${user.name}")
                    }
                }
                
                Log.d("UsersActivity", "Toplam kullanıcı sayısı: ${userList.size}")
                usersAdapter.notifyDataSetChanged()
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e("UsersActivity", "Firebase hatası: ${error.message}")
            }
        })
    }

    private fun sendCallRequest(user: User) {
        Log.d("UsersActivity", "sendCallRequest çağrıldı: ${user.name}")
        Toast.makeText(this, "${user.name} aranıyor...", Toast.LENGTH_SHORT).show()
        
        // CallActivity'yi başlat (arayan taraf)
        val intent = Intent(this, CallActivity::class.java)
        intent.putExtra("otherUserId", user.id)
        intent.putExtra("isInitiator", true)
        startActivity(intent)
    }
    
    private fun listenIncomingCall() {
        // Tüm activecalls'u dinle - bu kullanıcıya gelen çağrıları kontrol et
        incomingCallListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                for (callSnapshot in snapshot.children) {
                    val receiverId = callSnapshot.child("receiverId").getValue(String::class.java)
                    val status = callSnapshot.child("status").getValue(String::class.java)
                    val callerId = callSnapshot.child("callerId").getValue(String::class.java)
                    
                    // Eğer bu kullanıcıya gelen bir çağrı varsa ve durum ringing ise
                    if (receiverId == currentUserId && status == "ringing" && !callerId.isNullOrEmpty()) {
                        Log.d("UsersActivity", "Gelen çağrı tespit edildi: $callerId")
                        
                        // CallActivity'yi aç (aranan taraf)
                        val intent = Intent(this@UsersActivity, CallActivity::class.java)
                        intent.putExtra("otherUserId", callerId)
                        intent.putExtra("isInitiator", false)
                        startActivity(intent)
                        
                        // Listener'ı kaldır ki tekrar tekrar açmasın
                        removeIncomingCallListener()
                        break
                    }
                }
            }
            
            override fun onCancelled(error: DatabaseError) {
                Log.e("UsersActivity", "Incoming call listener error: ${error.message}")
            }
        }
        
        database.child("activeCalls").addValueEventListener(incomingCallListener!!)
    }

    
    private fun removeIncomingCallListener() {
        incomingCallListener?.let {
            database.child("activeCalls").removeEventListener(it)
            Log.d("UsersActivity", "Incoming call listener kaldırıldı")
        }
        incomingCallListener = null
    }

    private fun logout() {
        // SharedPreferences'ı temizle
        val sharedPreferences = getSharedPreferences("WebRTCPrefs", MODE_PRIVATE)
        sharedPreferences.edit().clear().apply()
        
        // MainActivity'ye dön
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // Listener'ı temizle
        removeIncomingCallListener()
    }
}
