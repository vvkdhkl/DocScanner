package com.docscanner.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.docscanner.R
import com.docscanner.data.ScannedDocument
import com.docscanner.databinding.ItemDocumentBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class ScannedDocAdapter(
    private val onItemClick: (ScannedDocument) -> Unit,
    private val onItemLongClick: (ScannedDocument) -> Unit
) : ListAdapter<ScannedDocument, ScannedDocAdapter.ViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemDocumentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemDocumentBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(doc: ScannedDocument) {
            binding.tvName.text = doc.name
            binding.tvDate.text = SimpleDateFormat("MMM dd, yyyy\nHH:mm", Locale.US)
                .format(Date(doc.timestamp))

            Glide.with(binding.root.context)
                .load(File(doc.thumbnailPath))
                .placeholder(R.drawable.ic_document_placeholder)
                .centerCrop()
                .into(binding.ivThumbnail)

            binding.root.setOnClickListener { onItemClick(doc) }
            binding.root.setOnLongClickListener {
                onItemLongClick(doc)
                true
            }
        }
    }

    class DiffCallback : DiffUtil.ItemCallback<ScannedDocument>() {
        override fun areItemsTheSame(old: ScannedDocument, new: ScannedDocument) = old.id == new.id
        override fun areContentsTheSame(old: ScannedDocument, new: ScannedDocument) = old == new
    }
}
