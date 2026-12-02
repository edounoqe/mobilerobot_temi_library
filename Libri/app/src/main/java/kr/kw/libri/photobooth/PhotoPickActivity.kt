package kr.kw.libri.photobooth

import kr.kw.libri.MainActivity
import kr.kw.libri.R

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity

/**
 * 고르기 화면 — 촬영 화면에서 찍은 사진([PhotoCaptureActivity.TOTAL_SHOTS]장) 중 프레임에 넣을 4장을 고른다.
 * 누른 순서가 곧 프레임 칸 순서(위 → 아래)다. 4장이 되면 결과 화면(합성·QR)으로 넘어간다.
 */
class PhotoPickActivity : ComponentActivity() {
    private var selectedFrameName = ""
    private var selectedFrameResId = R.drawable.frame_1_library
    private var photoPaths: ArrayList<String> = arrayListOf()

    /** 고른 사진의 번호(photoPaths 의 인덱스) — 고른 순서대로 */
    private val picked = ArrayList<Int>()
    private val cells = ArrayList<Cell>()
    private val thumbs = ArrayList<Bitmap>()

    private lateinit var txtPickCount: TextView
    private lateinit var btnMake: Button

    private class Cell(val box: FrameLayout, val image: ImageView, val badge: TextView)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_pick)

        selectedFrameName = intent.getStringExtra("selected_frame") ?: ""
        selectedFrameResId = intent.getIntExtra("selected_frame_res", R.drawable.frame_1_library)
        photoPaths = intent.getStringArrayListExtra("photo_paths") ?: arrayListOf()

        txtPickCount = findViewById(R.id.txtPickCount)
        btnMake = findViewById(R.id.btnMake)

        buildGrid(findViewById(R.id.pickGrid))
        loadThumbnails()
        refresh()

        btnMake.setOnClickListener { if (picked.size == PICK) goToResult() }
        findViewById<View>(R.id.btnReShoot).setOnClickListener { reShoot() }
        findViewById<View>(R.id.btnHome).setOnClickListener { navigateToHome() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** 4장씩 두 줄. 칸 비율은 프레임 사진 칸(약 3:2 가로)과 같게 맞춰, 보이는 대로 들어가게 한다 */
    private fun buildGrid(grid: LinearLayout) {
        val gap = dp(12)
        val perRow = 4
        val cellW = (resources.displayMetrics.widthPixels - dp(40) - gap * (perRow - 1)) / perRow
        val cellH = cellW * SLOT_H / SLOT_W
        photoPaths.indices.chunked(perRow).forEachIndexed { rowIndex, indices ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { if (rowIndex > 0) topMargin = gap }
            }
            for ((col, i) in indices.withIndex()) {
                val image = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(0xFF1E1A18.toInt())
                    contentDescription = "${i + 1}번째 사진"
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                }
                val badge = TextView(this).apply {
                    textSize = 22f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(0xFFFFFFFF.toInt())
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFD9412E.toInt()); setStroke(dp(2), 0xFFFFFFFF.toInt()) }
                    layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) }
                    visibility = View.GONE
                }
                val box = FrameLayout(this).apply {
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    layoutParams = LinearLayout.LayoutParams(cellW, cellH + dp(10)).apply { if (col < perRow - 1) marginEnd = gap }
                    addView(image)
                    addView(badge)
                    setOnClickListener { toggle(i) }
                }
                row.addView(box)
                cells.add(Cell(box, image, badge))
            }
            grid.addView(row)
        }
    }

    /** 원본은 크니까 작게 줄여서 읽는다 (8장 한꺼번에) */
    private fun loadThumbnails() {
        Thread {
            photoPaths.forEachIndexed { i, path ->
                val bmp = FrameComposer.loadThumbnail(path) ?: return@forEachIndexed
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        bmp.recycle()
                    } else {
                        thumbs.add(bmp)
                        cells.getOrNull(i)?.image?.setImageBitmap(bmp)
                    }
                }
            }
        }.start()
    }

    private fun toggle(i: Int) {
        if (i in picked) picked.remove(i) else if (picked.size < PICK) picked.add(i) else return
        refresh()
    }

    private fun refresh() {
        val full = picked.size == PICK
        cells.forEachIndexed { i, cell ->
            val order = picked.indexOf(i)
            val chosen = order >= 0
            cell.badge.visibility = if (chosen) View.VISIBLE else View.GONE
            cell.badge.text = (order + 1).toString()
            cell.box.background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (chosen) 0xFFFFF8D6.toInt() else 0xFFFFFDF8.toInt())
                setStroke(if (chosen) dp(5) else dp(2), if (chosen) 0xFFD9412E.toInt() else 0xFF24221F.toInt())
            }
            // 4장을 다 고르면 나머지는 흐리게 — 더 고를 수 없다는 표시
            cell.image.alpha = if (full && !chosen) 0.4f else 1f
        }
        txtPickCount.text = "${picked.size} / $PICK"
        btnMake.isEnabled = full
        btnMake.alpha = if (full) 1f else 0.5f
        btnMake.text = if (full) "이 4장으로 만들기  →" else "${PICK - picked.size}장 더 골라 주세요"
    }

    private fun goToResult() {
        val intent = Intent(this, PhotoResultActivity::class.java)
        intent.putExtra("selected_frame", selectedFrameName)
        intent.putExtra("selected_frame_res", selectedFrameResId)
        intent.putStringArrayListExtra("photo_paths", ArrayList(picked.map { photoPaths[it] }))
        startActivity(intent)
        finish()
    }

    private fun reShoot() {
        val intent = Intent(this, PhotoCaptureActivity::class.java)
        intent.putExtra("selected_frame", selectedFrameName)
        intent.putExtra("selected_frame_res", selectedFrameResId)
        startActivity(intent)
        finish()
    }

    private fun navigateToHome() {
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        cells.forEach { it.image.setImageDrawable(null) }
        thumbs.forEach { it.recycle() }
        thumbs.clear()
        super.onDestroy()
    }

    companion object {
        /** 프레임 칸 수 */
        private const val PICK = 4
        /** 프레임 사진 칸 크기(px, FrameSpecs) — 고르기 칸 비율을 여기에 맞춘다 */
        private const val SLOT_W = 1044
        private const val SLOT_H = 681
    }
}
