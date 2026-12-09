package net.osmand.aidlapi.map

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * LexLauncher's own stand-in, not OsmAnd code. OsmAnd+'s getAppInfo() reply is a Bundle holding
 * Parcelables of this class name; on Android 10 reading any key unparcels them all, so a class
 * with this exact name and a CREATOR must exist here or the read throws. Wire format, as OsmAnd's
 * AidlParams writes it: one Bundle with "latitude" and "longitude" (doubles).
 * Kept by name: minify is off (app/build.gradle.kts); add a -keep rule if it is ever turned on.
 */
class ALatLon(val latitude: Double, val longitude: Double) : Parcelable {
    override fun describeContents() = 0
    override fun writeToParcel(dest: Parcel, flags: Int) =
        dest.writeBundle(Bundle().apply { putDouble("latitude", latitude); putDouble("longitude", longitude) })

    companion object {
        @JvmField val CREATOR = object : Parcelable.Creator<ALatLon> {
            override fun createFromParcel(p: Parcel): ALatLon {
                val b = p.readBundle(ALatLon::class.java.classLoader) ?: Bundle()
                return ALatLon(b.getDouble("latitude"), b.getDouble("longitude"))
            }
            override fun newArray(size: Int) = arrayOfNulls<ALatLon>(size)
        }
    }
}
