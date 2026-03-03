package com.example.webrtc.signaling

import android.util.Log
import com.google.firebase.database.*
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription

class FirebaseSignalingClient(
    private val callId: String,
    private val onRemoteSessionReceived: (SessionDescription) -> Unit,
    private val onIceCandidateReceived: (IceCandidate) -> Unit,
    private val isInitiator: Boolean
) {

    private val database = FirebaseDatabase.getInstance().getReference()
    private val callRef = database.child("calls").child(callId)
    private var offerListener: ValueEventListener? = null
    private var answerListener: ValueEventListener? = null
    private var candidatesListener: ChildEventListener? = null
    private var hasReceivedOffer = false
    private var hasReceivedAnswer = false

    private val myNode = if (isInitiator) "caller_candidates" else "callee_candidates"
    private val remoteNode = if (isInitiator) "callee_candidates" else "caller_candidates"

    fun sendOffer(offer: SessionDescription) {
        Log.d("FirebaseSignaling", "Sending offer for callId: $callId")
        callRef.child("offer").setValue(offer.description)
            .addOnSuccessListener { Log.d("FirebaseSignaling", "Offer sent successfully") }
            .addOnFailureListener { e -> Log.e("FirebaseSignaling", "Failed to send offer: ${e.message}") }
    }

    fun sendAnswer(answer: SessionDescription) {
        Log.d("FirebaseSignaling", "Sending answer for callId: $callId")
        callRef.child("answer").setValue(answer.description)
            .addOnSuccessListener { Log.d("FirebaseSignaling", "Answer sent successfully") }
            .addOnFailureListener { e -> Log.e("FirebaseSignaling", "Failed to send answer: ${e.message}") }
    }

    fun sendIceCandidate(candidate: IceCandidate) {
        Log.d("FirebaseSignaling", "Sending ICE to $myNode: sdpMid=${candidate.sdpMid}, index=${candidate.sdpMLineIndex}")
        val candidateMap = mapOf(
            "sdp" to candidate.sdp,
            "sdpMid" to (candidate.sdpMid ?: "0"),  // null kontrolü
            "sdpMLineIndex" to candidate.sdpMLineIndex
        )
        callRef.child(myNode).push().setValue(candidateMap)
            .addOnSuccessListener { Log.d("FirebaseSignaling", "ICE sent to $myNode") }
            .addOnFailureListener { e -> Log.e("FirebaseSignaling", "ICE send failed: ${e.message}") }
    }

    fun listenForRemoteSession() {
        Log.d("FirebaseSignaling", "Listening for remote session: $callId (isInitiator=$isInitiator)")
        Log.d("FirebaseSignaling", "My node: $myNode, Remote node: $remoteNode")
        Log.d("FirebaseSignaling", "Firebase path: calls/$callId")

        offerListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                Log.d("FirebaseSignaling", "🔔 OFFER listener triggered - exists: ${snapshot.exists()}, value: ${snapshot.value}")
                val offer = snapshot.getValue(String::class.java)
                Log.d("FirebaseSignaling", "OFFER parsed: ${if (offer != null) "${offer.take(50)}..." else "NULL"}")
                
                if (offer != null && !hasReceivedOffer) {
                    Log.d("FirebaseSignaling", "✅ Received OFFER (length: ${offer.length})")
                    hasReceivedOffer = true
                    onRemoteSessionReceived(SessionDescription(SessionDescription.Type.OFFER, offer))
                } else if (offer == null) {
                    Log.w("FirebaseSignaling", "⚠️ OFFER is NULL - arayan taraf henüz göndermemiş olabilir")
                } else if (hasReceivedOffer) {
                    Log.d("FirebaseSignaling", "ℹ️ OFFER already received, ignoring duplicate")
                }
            }
            override fun onCancelled(error: DatabaseError) {
                Log.e("FirebaseSignaling", "❌ Offer listen failed: ${error.message}")
            }
        }
        callRef.child("offer").addValueEventListener(offerListener!!)
        Log.d("FirebaseSignaling", "✓ OFFER listener attached to: calls/$callId/offer")

        answerListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                Log.d("FirebaseSignaling", "🔔 ANSWER listener triggered - exists: ${snapshot.exists()}, value: ${snapshot.value}")
                val answer = snapshot.getValue(String::class.java)
                Log.d("FirebaseSignaling", "ANSWER parsed: ${if (answer != null) "${answer.take(50)}..." else "NULL"}")
                
                if (answer != null && !hasReceivedAnswer) {
                    Log.d("FirebaseSignaling", "✅ Received ANSWER (length: ${answer.length})")
                    hasReceivedAnswer = true
                    onRemoteSessionReceived(SessionDescription(SessionDescription.Type.ANSWER, answer))
                } else if (answer == null) {
                    Log.d("FirebaseSignaling", "ℹ️ ANSWER is NULL - henüz gönderilmemiş")
                } else if (hasReceivedAnswer) {
                    Log.d("FirebaseSignaling", "ℹ️ ANSWER already received, ignoring duplicate")
                }
            }
            override fun onCancelled(error: DatabaseError) {
                Log.e("FirebaseSignaling", "❌ Answer listen failed: ${error.message}")
            }
        }
        callRef.child("answer").addValueEventListener(answerListener!!)
        Log.d("FirebaseSignaling", "✓ ANSWER listener attached to: calls/$callId/answer")

        candidatesListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                Log.d("FirebaseSignaling", "🔔 ICE candidate listener triggered from $remoteNode")
                val data = snapshot.value as? Map<*, *>
                if (data == null) {
                    Log.w("FirebaseSignaling", "⚠️ ICE candidate data is NULL")
                    return
                }
                val sdp = data["sdp"] as? String
                if (sdp == null) {
                    Log.w("FirebaseSignaling", "⚠️ ICE candidate SDP is NULL")
                    return
                }
                val sdpMid = data["sdpMid"] as? String ?: "0"
                val sdpMLineIndex = when (val idx = data["sdpMLineIndex"]) {
                    is Long -> idx.toInt()
                    is Int -> idx
                    else -> 0
                }
                Log.d("FirebaseSignaling", "✅ Received ICE from $remoteNode: sdpMid=$sdpMid, index=$sdpMLineIndex, sdp=${sdp.take(30)}...")
                onIceCandidateReceived(IceCandidate(sdpMid, sdpMLineIndex, sdp))
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {
                Log.e("FirebaseSignaling", "Candidates listen failed: ${error.message}")
            }
        }
        callRef.child(remoteNode).addChildEventListener(candidatesListener!!)
    }

    fun removeListeners() {
        Log.d("FirebaseSignaling", "Removing listeners")
        offerListener?.let { callRef.child("offer").removeEventListener(it) }
        answerListener?.let { callRef.child("answer").removeEventListener(it) }
        candidatesListener?.let { callRef.child(remoteNode).removeEventListener(it) }
        callRef.removeValue()
    }
}