package com.medireminder.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "patients")
data class Patient(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val clinic: String = "", val notes: String = "")

@Entity(tableName = "medicines")
data class Medicine(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val name: String, val dose: String, val time: String, val instructions: String = "", val active: Boolean = true)

@Entity(tableName = "appointments")
data class Appointment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val title: String, val date: String, val time: String, val location: String = "", val notes: String = "")

@Entity(tableName = "health_records")
data class HealthRecord(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val category: String, val value: String, val unit: String = "", val recordedAt: String, val notes: String = "")
