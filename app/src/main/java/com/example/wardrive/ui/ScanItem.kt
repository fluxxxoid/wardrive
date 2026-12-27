package com.example.wardrive.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import com.example.wardrive.R

data class ScanItem(
    val title: String,
    val detail: String,
    val coords: String,
    val rssi: Int? = null
)

class ScanItemAdapter(context: android.content.Context) :
    ArrayAdapter<ScanItem>(context, R.layout.item_scan) {

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: LayoutInflater.from(context)
            .inflate(R.layout.item_scan, parent, false)
        val item = getItem(position) ?: return view
        view.findViewById<TextView>(R.id.tvTitle).text = item.title
        val detail = view.findViewById<TextView>(R.id.tvDetail)
        detail.text = item.detail
        item.rssi?.let {
            detail.setTextColor(
                when {
                    it >= -60 -> 0xFF39FF13.toInt()
                    it >= -80 -> 0xFFFFB000.toInt()
                    else -> 0xFFFF4444.toInt()
                }
            )
        }
        view.findViewById<TextView>(R.id.tvCoords).text = item.coords
        return view
    }
}
