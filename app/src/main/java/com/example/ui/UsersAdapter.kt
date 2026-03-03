package com.example.ui

import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.webrtc.R
import com.example.webrtc.data.User

class UsersAdapter(
    private val users: List<User>,
    private val onVideoCallClick: (User) -> Unit
) : RecyclerView.Adapter<UsersAdapter.UserViewHolder>() {

    inner class UserViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvName: TextView = itemView.findViewById(R.id.tvUserName)
        val btnVideoCall: ImageButton = itemView.findViewById(R.id.btnViewStream)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UserViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_user, parent, false)
        return UserViewHolder(view)
    }

    override fun onBindViewHolder(holder: UserViewHolder, position: Int) {
        val user = users[position]
        holder.tvName.text = user.name
        
        Log.d("UsersAdapter", "Kullanıcı bağlandı: ${user.name}, position: $position")

        // Her kullanıcı için arama butonunu aktif yap
        holder.btnVideoCall.isEnabled = true
        holder.btnVideoCall.alpha = 1.0f

        holder.btnVideoCall.setOnClickListener {
            Log.d("UsersAdapter", "Video call butonu tıklandı: ${user.name}")
            onVideoCallClick(user)
        }
    }

    override fun getItemCount(): Int = users.size
}
