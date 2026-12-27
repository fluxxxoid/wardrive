package com.example.wardrive.export

import android.content.Context
import android.net.Uri
import com.example.wardrive.data.BleDevice
import com.example.wardrive.data.TrackPoint
import com.example.wardrive.data.WifiScan
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Exporter {

    private fun iso(ts: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(ts))
    }

    private fun esc(s: String?): String =
        (s ?: "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")

    fun exportGpx(
        context: Context,
        uri: Uri,
        wifi: List<WifiScan>,
        ble: List<BleDevice>,
        track: List<TrackPoint>
    ) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            OutputStreamWriter(out).use { w ->
                w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                w.write("<gpx version=\"1.1\" creator=\"Wardrive\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")

                w.write("<trk><name>Wardrive track</name><trkseg>\n")
                track.forEach { p ->
                    w.write("<trkpt lat=\"${p.latitude}\" lon=\"${p.longitude}\">")
                    w.write("<ele>${p.altitude ?: 0}</ele>")
                    w.write("<time>${iso(p.timestamp)}</time></trkpt>\n")
                }
                w.write("</trkseg></trk>\n")

                wifi.filter { it.latitude != null && it.longitude != null }.forEach { s ->
                    w.write("<wpt lat=\"${s.latitude}\" lon=\"${s.longitude}\">")
                    w.write("<name>${esc(s.ssid ?: s.bssid ?: "wifi")}</name>")
                    w.write("<desc>Wi-Fi | BSSID: ${esc(s.bssid)} | RSSI: ${s.rssi} | Freq: ${s.frequency} MHz | Cap: ${esc(s.capabilities)} | Time: ${iso(s.timestamp)}</desc>")
                    w.write("</wpt>\n")
                }

                ble.filter { it.latitude != null && it.longitude != null }.forEach { d ->
                    w.write("<wpt lat=\"${d.latitude}\" lon=\"${d.longitude}\">")
                    w.write("<name>${esc(d.name ?: d.address ?: "ble")}</name>")
                    w.write("<desc>BLE | Addr: ${esc(d.address)} | RSSI: ${d.rssi} | Services: ${esc(d.serviceUuids)} | Time: ${iso(d.timestamp)}</desc>")
                    w.write("</wpt>\n")
                }

                w.write("</gpx>\n")
            }
        }
    }

    fun exportKml(
        context: Context,
        uri: Uri,
        wifi: List<WifiScan>,
        ble: List<BleDevice>,
        track: List<TrackPoint>
    ) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            OutputStreamWriter(out).use { w ->
                w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                w.write("<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>Wardrive</name>\n")

                if (track.size > 1) {
                    w.write("<Placemark><name>Track</name><Style><LineStyle><color>ff0000ff</color><width>3</width></LineStyle></Style>")
                    w.write("<LineString><coordinates>")
                    track.forEach { w.write("${it.longitude},${it.latitude},${it.altitude ?: 0} ") }
                    w.write("</coordinates></LineString></Placemark>\n")
                }

                wifi.filter { it.latitude != null && it.longitude != null }.forEach { s ->
                    w.write("<Placemark><name>${esc(s.ssid ?: s.bssid ?: "wifi")}</name>")
                    w.write("<description>Wi-Fi BSSID=${esc(s.bssid)} RSSI=${s.rssi} Freq=${s.frequency}MHz Cap=${esc(s.capabilities)}</description>")
                    w.write("<Point><coordinates>${s.longitude},${s.latitude},${s.altitude ?: 0}</coordinates></Point></Placemark>\n")
                }

                ble.filter { it.latitude != null && it.longitude != null }.forEach { d ->
                    w.write("<Placemark><name>${esc(d.name ?: d.address ?: "ble")}</name>")
                    w.write("<description>BLE addr=${esc(d.address)} RSSI=${d.rssi} Services=${esc(d.serviceUuids)}</description>")
                    w.write("<Style><IconStyle><color>ff00ff00</color></IconStyle></Style>")
                    w.write("<Point><coordinates>${d.longitude},${d.latitude},${d.altitude ?: 0}</coordinates></Point></Placemark>\n")
                }

                w.write("</Document></kml>\n")
            }
        }
    }

    fun exportCsv(
        context: Context,
        uri: Uri,
        wifi: List<WifiScan>,
        ble: List<BleDevice>,
        track: List<TrackPoint>
    ) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            OutputStreamWriter(out).use { w ->
                w.write("type,timestamp,ssid_or_name,mac,rssi,extra,lat,lon,alt\n")
                wifi.forEach { s ->
                    w.write("wifi,${iso(s.timestamp)},\"${(s.ssid ?: "").replace("\"", "\"\"")}",${s.bssid},${s.rssi},\"${(s.capabilities ?: "").replace("\"", "\"\"")},${s.frequency}MHz,${s.latitude ?: ""},${s.longitude ?: ""},${s.altitude ?: ""}\n")
                }
                ble.forEach { d ->
                    w.write("ble,${iso(d.timestamp)},\"${(d.name ?: "").replace("\"", "\"\"")},${d.address},${d.rssi},\"${(d.serviceUuids ?: "").replace("\"", "\"\"")},,${d.latitude ?: ""},${d.longitude ?: ""},${d.altitude ?: ""}\n")
                }
                track.forEach { p ->
                    w.write("track,${iso(p.timestamp)},,,,,${p.latitude},${p.longitude},${p.altitude ?: ""}\n")
                }
            }
        }
    }
}
