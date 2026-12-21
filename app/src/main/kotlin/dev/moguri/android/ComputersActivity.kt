package dev.moguri.android

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity

/** The computers this phone is paired with: switch to one, rename it, remove it or add another. */
class ComputersActivity : ComponentActivity() {
    private lateinit var computers: ComputerStore
    private var dialog: AlertDialog? = null
    private var eraser: SiteEraser? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        computers = ComputerStore(this)
        setContentView(R.layout.activity_computers)
        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<Button>(R.id.add).setOnClickListener { startActivity(Intent(this, SetupActivity::class.java)) }
        findViewById<Button>(R.id.about).setOnClickListener { startActivity(Intent(this, AboutActivity::class.java)) }
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        eraser?.close()
        super.onDestroy()
    }

    private fun show() {
        val list = findViewById<ViewGroup>(R.id.computers)
        val current = computers.current()
        val notifications = NotificationStore(this)
        list.removeAllViews()
        val all = computers.all()
        if (all.isEmpty()) {
            startActivity(Intent(this, SetupActivity::class.java))
            return finish()
        }
        for (computer in all) {
            val row = layoutInflater.inflate(R.layout.item_computer, list, false)
            row.findViewById<TextView>(R.id.name).text = if (computer == current) getString(R.string.computers_current, computer.name) else computer.name
            val address = computer.origin.removePrefix("https://")
            row.findViewById<TextView>(R.id.address).text = if (notifications.link(computer.origin) == null) address else getString(R.string.computers_notifying, address)
            row.findViewById<View>(R.id.open).setOnClickListener {
                startActivity(MainActivity.open(this, "${computer.origin}/"))
                finish()
            }
            row.findViewById<Button>(R.id.rename).apply { contentDescription = getString(R.string.computers_rename_label, computer.name) }.setOnClickListener { rename(computer) }
            row.findViewById<Button>(R.id.remove).apply { contentDescription = getString(R.string.computers_remove_label, computer.name) }.setOnClickListener { remove(computer) }
            list.addView(row)
        }
        findViewById<View>(R.id.delivery).visibility = if (notifications.links().isEmpty()) View.GONE else View.VISIBLE
    }

    private fun rename(computer: Computer) {
        val input = EditText(this).apply {
            setText(computer.name)
            setSingleLine()
            hint = getString(R.string.setup_name)
            filters = arrayOf(InputFilter.LengthFilter(Computers.MAX_NAME_LENGTH))
        }
        dialog = AlertDialog.Builder(this).setTitle(R.string.computers_rename).setView(input)
            .setPositiveButton(R.string.computers_save) { _, _ ->
                computers.put(computer.origin, input.text.toString())
                show()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun remove(computer: Computer) {
        dialog = AlertDialog.Builder(this).setTitle(getString(R.string.computers_remove_title, computer.name)).setMessage(R.string.computers_remove_body)
            .setPositiveButton(R.string.computers_remove) { _, _ ->
                // First, so that the open page cannot write its pairing back.
                MainActivity.close(computer.origin)
                NotificationStore(this).disable(computer.origin)
                notificationSync.sync()
                eraser?.close()
                eraser = SiteEraser(this, computer.origin) { erased ->
                    // Kept in the list when its pairing could not be deleted, so the person can try again.
                    if (erased) computers.remove(computer.origin) else Toast.makeText(this, R.string.computers_remove_failed, Toast.LENGTH_LONG).show()
                    show()
                }
            }
            .setNegativeButton(R.string.cancel, null).show()
    }
}
