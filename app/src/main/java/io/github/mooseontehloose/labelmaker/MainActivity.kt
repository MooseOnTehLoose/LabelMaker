package io.github.mooseontehloose.labelmaker

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import io.github.mooseontehloose.labelmaker.barcode.BarcodeType
import io.github.mooseontehloose.labelmaker.barcode.Barcodes

/** A placeholder screen until the label editor exists. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val sample = "TL-00042"
        val m = Barcodes.modules(BarcodeType.CODE_128, sample)
        val pixels = IntArray(m.width) { x -> if (m.get(x, 0)) Color.BLACK else Color.WHITE }
        val bitmap = Bitmap.createBitmap(pixels, m.width, 1, Bitmap.Config.ARGB_8888)
        // Scaled up by the ImageView without smoothing, so bars stay sharp.
        val image = findViewById<ImageView>(R.id.sample_barcode)
        image.setImageDrawable(android.graphics.drawable.BitmapDrawable(resources, bitmap).apply { isFilterBitmap = false })
        image.scaleType = ImageView.ScaleType.FIT_XY
        findViewById<TextView>(R.id.sample_caption).text = getString(R.string.sample_caption, sample)
    }
}
