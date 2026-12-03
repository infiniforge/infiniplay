package com.infiniplay

import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.*
import com.infinifolder.archive.*
import io.github.gretchycat.infiniselect.*
import org.json.JSONArray
import java.io.*

/** Test-only storage owner. Emulates Folder's public IPC; production Play never reads archive bytes. */
internal class FolderRelaySmoke(base: Context, private val work: File): ContextWrapper(base), Closeable {
    private data class Location(val file: File, val path: String)
    private val locations = linkedMapOf<String, Location>()
    private val trees = mutableMapOf<File, ArchiveTree>()
    private val reader = ArchiveReader(File(work,"relay-reader").apply {mkdirs()})
    var listings = 0; private set
    var opens = 0; private set
    var loadingReplies = 0; private set
    var malformed = false
    private val pending = java.util.concurrent.atomic.AtomicInteger()
    private fun location(uri: Uri): Location = if(uri.scheme=="file") Location(File(uri.path!!), "") else locations.getValue(uri.lastPathSegment!!)
    private fun uri(location: Location): Uri {
        val token = locations.entries.firstOrNull {it.value==location}?.key ?: java.util.UUID.randomUUID().toString().also {locations[it]=location}
        return Uri.parse("fixture://opaque/$token")
    }
    private fun tree(file: File) = trees.getOrPut(file) {
        FileBlockDevice(RandomAccessFile(file,"r"),true).use {device ->
            reader.catalogForImport(file.name,{file.inputStream()},device=device)
        }
    }
    private val provider=object: ContentProvider() {
        override fun onCreate()=true
        override fun query(u:Uri,p:Array<out String>?,s:String?,a:Array<out String>?,o:String?):Cursor?=null
        override fun getType(u:Uri)="application/octet-stream"
        override fun insert(u:Uri,v:ContentValues?):Uri?=throw UnsupportedOperationException()
        override fun delete(u:Uri,s:String?,a:Array<out String>?)=0
        override fun update(u:Uri,v:ContentValues?,s:String?,a:Array<out String>?)=0
        override fun call(method:String,arg:String?,extras:Bundle?):Bundle? {
            val args=extras ?: Bundle()
            if(method==FolderStorage.LIST) {
                listings++
                if(loadingReplies==0) {loadingReplies++;return Bundle().apply {putInt("version",1);putString("entries","[]");putInt("next",-1);putBoolean("loading",true)}}
                val at=location(Uri.parse(args.getString("directory")!!))
                val rows=tree(at.file).list(at.path).map {entry ->
                    val leaf = uri(Location(at.file,entry.path))
                    val container = !entry.isDirectory && ArchiveFormats.isArchive(entry.name,entry.mimeType)
                    DirectoryListingEntry(if(container)leaf.toString().replace("fixture://opaque/","fixture://browse/") else leaf.toString(),if(malformed)"../unsafe" else entry.name,entry.name,if(container)"vnd.android.document/directory" else entry.mimeType,entry.isDirectory || container,entry.sizeBytes,0,entry.isSymbolicLink,entry.readError,if(container)leaf.toString() else null)
                }
                return Bundle().apply {
                    putInt("version",1)
                    putString("entries",JSONArray().apply {rows.drop(args.getInt("offset")).take(256).forEach {put(it.toJson())}}.toString())
                    putInt("next",if(args.getInt("offset")+256<rows.size)args.getInt("offset")+256 else -1)
                }
            }
            if(method==FileSelectionContract.STORAGE_METHOD_RESOLVE_SOURCE) {
                val authoritative=Uri.parse(args.getString(FileSelectionContract.STORAGE_EXTRA_SOURCE_URI)!!)
                val at=location(authoritative)
                val access=Uri.parse("content://com.infiniplay.fixture/${uri(at).lastPathSegment}")
                return Bundle().apply {
                    putString(FileSelectionContract.STORAGE_EXTRA_CONTENT_URI,access.toString())
                    putString(FileSelectionContract.STORAGE_EXTRA_AUTHORITATIVE_URI,authoritative.toString())
                }
            }
            return null
        }
        override fun openFile(u:Uri,mode:String):ParcelFileDescriptor {
            check(mode=="r");opens++
            val at=location(u)
            if(at.path.isEmpty()) {
                check(!MediaSources.isArchive(at.file.name)) { "Play opened an outer archive instead of browsing through InfiniSelect" }
                return ParcelFileDescriptor.open(at.file,ParcelFileDescriptor.MODE_READ_ONLY)
            }
            // The fixture provider publishes stream-only decoded entries, exercising Play's pipe path.
            val pair=ParcelFileDescriptor.createReliablePipe()
            pending.incrementAndGet()
            Thread({
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(pair[1]).use {out ->
                        reader.openImportEntry(at.file.name,at.path,{at.file.inputStream()},4L*1024*1024*1024).use {it.copyTo(out)}
                    }
                } catch(error:Throwable) {runCatching {pair[1].closeWithError(error.message ?: "Fixture read failed")}}
                finally {pending.decrementAndGet()}
            },"Fixture entry stream").start()
            return pair[0]
        }
    }
    private val resolver:ContentResolver
    init {
        provider.attachInfo(this,ProviderInfo().apply {authority="com.infiniplay.fixture";applicationInfo=base.applicationInfo})
        resolver=ContentResolver.wrap(provider)
    }
    override fun getApplicationContext():Context=this
    override fun getContentResolver()=resolver
    override fun checkUriPermission(uri:Uri,pid:Int,uid:Int,flags:Int)=PackageManager.PERMISSION_GRANTED
    override fun close() {
        val deadline=SystemClock.elapsedRealtime()+5000
        while(pending.get()>0 && SystemClock.elapsedRealtime()<deadline)Thread.sleep(10)
        check(pending.get()==0) {"Fixture provider still has open streams"}
    }
}
