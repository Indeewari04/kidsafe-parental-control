package lk.kidsafe.child

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors

class WebFilterService : VpnService() {

    companion object {
        private const val VPN_ADDRESS = "10.111.222.1"
        private const val VPN_DNS = "10.111.222.2"
        private const val NORMAL_DNS = "8.8.8.8"   // Google DNS
        private const val FAMILY_DNS = "1.1.1.3"   // Cloudflare for Families: blocks adult & malware sites

        @Volatile var running = false
    }

    private var vpn: ParcelFileDescriptor? = null
    private val workers = Executors.newFixedThreadPool(4)
    private var listener: ListenerRegistration? = null

    @Volatile private var blockAdult = true
    @Volatile private var blockedSites: List<String> = emptyList()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY

        // Create a VPN that only catches DNS requests
        vpn = Builder()
            .setSession("KidSafe Web Filter")
            .addAddress(VPN_ADDRESS, 32)
            .addDnsServer(VPN_DNS)
            .addRoute(VPN_DNS, 32)
            .setBlocking(true)
            .establish()

        if (vpn == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        running = true
        listenForRules()
        reportStatus(true)
        Thread { readLoop() }.start()
        return START_STICKY
    }

    // Get the parent's web rules from Firebase
    private fun listenForRules() {
        listener = FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(this))
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val web = snap.get("webRules") as? Map<*, *>
                blockAdult = web?.get("blockAdult") as? Boolean ?: true
                blockedSites = (web?.get("blockedSites") as? List<*>)
                    ?.mapNotNull { it?.toString()?.lowercase() }
                    ?: emptyList()
            }
    }

    // Tell the parent if the web filter is ON or OFF
    private fun reportStatus(active: Boolean) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(this))
            .set(
                hashMapOf(
                    "childUid" to uid,
                    "webFilterActive" to active,
                    "webFilterUpdatedAt" to System.currentTimeMillis()
                ),
                SetOptions.merge()
            )
    }

    // Read DNS packets coming from apps
    private fun readLoop() {
        val fd = vpn ?: return
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(32767)
        try {
            while (running) {
                val length = input.read(buffer)
                if (length <= 0) continue
                val packet = buffer.copyOf(length)
                workers.execute { handlePacket(packet, output) }
            }
        } catch (e: Exception) {
            // VPN was closed
        }
    }

    private fun handlePacket(packet: ByteArray, output: FileOutputStream) {
        try {
            if ((packet[0].toInt() shr 4) != 4) return          // only IPv4
            if (packet[9].toInt() != 17) return                 // only UDP

            val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
            val totalLen = minOf(readU16(packet, 2), packet.size)
            val dstPort = readU16(packet, ipHeaderLen + 2)
            if (dstPort != 53) return                           // only DNS

            val dnsQuery = packet.copyOfRange(ipHeaderLen + 8, totalLen)
            val domain = readDomain(dnsQuery) ?: return

            val dnsResponse = if (isBlocked(domain)) {
                blockedResponse(dnsQuery)
            } else {
                forward(dnsQuery) ?: return
            }

            val reply = buildReply(packet, ipHeaderLen, dnsResponse)
            synchronized(output) { output.write(reply) }
        } catch (e: Exception) {
            // ignore broken packets
        }
    }

    // Example: blocked "tiktok.com" also blocks "www.tiktok.com"
    private fun isBlocked(domain: String): Boolean {
        return blockedSites.any { domain == it || domain.endsWith(".$it") }
    }

    // Reads the website name from a DNS question
    private fun readDomain(dns: ByteArray): String? {
        if (dns.size < 13) return null
        val sb = StringBuilder()
        var i = 12
        while (i < dns.size) {
            val len = dns[i].toInt() and 0xFF
            if (len == 0) break
            if (len > 63 || i + 1 + len > dns.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(dns, i + 1, len, Charsets.US_ASCII))
            i += len + 1
        }
        return sb.toString().lowercase()
    }

    // Answers "this website does not exist"
    private fun blockedResponse(query: ByteArray): ByteArray {
        var i = 12
        while (i < query.size && query[i].toInt() != 0) {
            i += (query[i].toInt() and 0xFF) + 1
        }
        val questionEnd = minOf(i + 5, query.size)
        val response = query.copyOfRange(0, questionEnd)
        response[2] = (query[2].toInt() or 0x80).toByte()   // this is a response
        response[3] = 0x83.toByte()                          // NXDOMAIN (not found)
        for (j in 6 until 12) response[j] = 0                 // no answers
        return response
    }

    // Sends the question to the real DNS server and returns the answer
    private fun forward(query: ByteArray): ByteArray? {
        val server = if (blockAdult) FAMILY_DNS else NORMAL_DNS
        val socket = DatagramSocket()
        return try {
            protect(socket)
            socket.soTimeout = 5000
            socket.send(DatagramPacket(query, query.size, InetAddress.getByName(server), 53))
            val buf = ByteArray(4096)
            val resp = DatagramPacket(buf, buf.size)
            socket.receive(resp)
            buf.copyOf(resp.length)
        } catch (e: Exception) {
            null
        } finally {
            socket.close()
        }
    }

    // Wraps the DNS answer in IP + UDP headers to send back to the app
    private fun buildReply(request: ByteArray, ipHeaderLen: Int, dns: ByteArray): ByteArray {
        val totalLen = 20 + 8 + dns.size
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45
        writeU16(out, 2, totalLen)
        out[8] = 64      // TTL
        out[9] = 17      // UDP
        System.arraycopy(request, 16, out, 12, 4)   // from: DNS address
        System.arraycopy(request, 12, out, 16, 4)   // to: the app
        writeU16(out, 10, ipChecksum(out, 20))

        // UDP header
        writeU16(out, 20, 53)
        writeU16(out, 22, readU16(request, ipHeaderLen))
        writeU16(out, 24, 8 + dns.size)

        System.arraycopy(dns, 0, out, 28, dns.size)
        return out
    }

    private fun ipChecksum(data: ByteArray, len: Int): Int {
        var sum = 0
        var i = 0
        while (i < len) {
            sum += readU16(data, i)
            i += 2
        }
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }

    private fun readU16(b: ByteArray, i: Int): Int {
        return ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    }

    private fun writeU16(b: ByteArray, i: Int, value: Int) {
        b[i] = (value shr 8).toByte()
        b[i + 1] = value.toByte()
    }

    private fun stopVpn() {
        if (!running) return
        running = false
        reportStatus(false)
        listener?.remove()
        try {
            vpn?.close()
        } catch (e: Exception) {
        }
        vpn = null
        workers.shutdownNow()
    }

    // Called when the user turns off the VPN in settings
    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}