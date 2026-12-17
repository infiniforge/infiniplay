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
    var favoriteServiceStarts=0
    override fun startForegroundService(intent:Intent):ComponentName {
        check(intent.component?.className==FavoriteTransferService::class.java.name)
        favoriteServiceStarts++
        return checkNotNull(intent.component)
    }
    private data class Location(val file: File, val path: String)
    private val locations = linkedMapOf<String, Location>()
    private val trees = mutableMapOf<File, ArchiveTree>()
    private val reader = ArchiveReader(File(work,"relay-reader").apply {mkdirs()})
    var listings = 0; private set
    var opens = 0; private set
    var loadingReplies = 0; private set
    var nextListingLoading = false
    var malformed = false
    var deniedName: String? = null
    @Volatile var deniedMemberExtension: String? = null
    var allowRandomEntries=true
    var allowArchiveCopy=false
    var allowWrites=false
    var deniedPrefix:File?=null
    var publications=0;private set
    private val preferenceData=mutableMapOf<String,MutableMap<String,Any>>()
    private val pending = java.util.concurrent.atomic.AtomicInteger()
    private fun location(uri: Uri): Location = when {
        uri.scheme=="file" -> Location(File(uri.path!!),"")
        uri.authority=="com.infiniplay.infiniselect.documents" -> Location(File(getSharedPreferences("libinfiniselect.documents",0).getString("${uri.lastPathSegment}.path",null)
            ?: error("Unknown publication source")),"")
        else -> locations.getValue(uri.lastPathSegment!!)
    }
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
        override fun query(u:Uri,p:Array<out String>?,s:String?,a:Array<out String>?,o:String?):Cursor? {
            val at=location(u)
            val name=if(at.path.isEmpty()) at.file.name else at.path.substringAfterLast('/')
            return android.database.MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME,android.provider.OpenableColumns.SIZE)).apply {
                addRow(arrayOf(name,if(at.path.isEmpty()) at.file.length() else null))
            }
        }
        override fun getType(u:Uri)="application/octet-stream"
        override fun insert(u:Uri,v:ContentValues?):Uri?=throw UnsupportedOperationException()
        override fun delete(u:Uri,s:String?,a:Array<out String>?)=0
        override fun update(u:Uri,v:ContentValues?,s:String?,a:Array<out String>?)=0
        override fun call(method:String,arg:String?,extras:Bundle?):Bundle? {
            val args=extras ?: Bundle()
            if(method==FolderStorage.COLLECTION) {
                val directory=CollectionScope.directory(File(work,"published-internal"),"com.infiniplay",args.getString("client")!!,args.getStringArrayList("segments").orEmpty())
                check(directory.isDirectory || directory.mkdirs())
                val target=when(args.getString("operation")) {
                    "migrate" -> { CollectionScope.migrate(File(work,"published-internal"),"com.infiniplay",args.getString("client")!!,args.getStringArrayList("fromSegments").orEmpty(),args.getStringArrayList("segments").orEmpty()); directory }
                    "update" -> { FileShortcut.decode(args.getString("shortcut")!!).updateExisting(directory); directory }
                    "directory" -> directory
                    "put" -> FileShortcut.decode(args.getString("shortcut")!!).writeTo(directory)
                    "remove" -> {CollectionScope.remove(directory,FileShortcut.decode(args.getString("shortcut")!!).targetUri);directory}
                    "discard-media" -> {CollectionScope.discardMedia(directory);directory}
                    "publish-media" -> {
                        val source=Uri.parse(args.getString("source")!!)
                        check(source.authority=="com.infiniplay.infiniselect.documents")
                        publications++
                        location(source).file.inputStream().use {CollectionScope.publishMedia(directory,args.getString("relative")!!,it,args.getLong("bytes")) {done,total ->
                            args.getParcelable<ResultReceiver>("progress")?.send(0,Bundle().apply {putLong("bytes",done);putLong("total",total)})
                        }}
                    }
                    else -> error("Unknown fixture collection operation")
                }
                return Bundle().apply {putString("uri",Uri.fromFile(target).toString())}
            }
            if(method==FolderStorage.LIST) {
                listings++
                if (loadingReplies == 0 || nextListingLoading) {
                    nextListingLoading = false
                    loadingReplies++
                    return Bundle().apply {
                        putInt("version", 1)
                        putString("entries", "[]")
                        putInt("next", -1)
                        putBoolean("loading", true)
                    }
                }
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
                    putString(FileSelectionContract.STORAGE_EXTRA_DISPLAY_NAME,if(at.path.isEmpty()) at.file.name else at.path.substringAfterLast('/'))
                    if(at.path.isEmpty()) putLong(FileSelectionContract.STORAGE_EXTRA_SIZE_BYTES,at.file.length())
                }
            }
            return null
        }
        override fun openFile(u:Uri,mode:String):ParcelFileDescriptor {
            if(deniedPrefix?.let {location(u).file.toPath().startsWith(it.toPath())}==true)throw FileNotFoundException("Fixture original source is offline")
            if(location(u).file.name==deniedName) throw FileNotFoundException("Fixture gateway denied companion")
            check(mode=="r" || (mode=="rw" && allowWrites)) {"Fixture document has no write grant"};opens++
            val at=location(u)
            if (deniedMemberExtension?.let { at.path.endsWith(it, true) } == true)
                throw FileNotFoundException("Fixture archive member is unavailable")
            if(at.path.isEmpty()) {
                check(allowArchiveCopy || !MediaSources.isArchive(at.file.name)) { "Play opened an outer archive instead of browsing through InfiniSelect" }
                return ParcelFileDescriptor.open(at.file,if(mode=="rw")ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY)
            }
            if(allowRandomEntries) {
                check(mode=="r")
                val cache=File(work,"provider-entry-fixtures").apply {mkdirs()}
                val target=File(cache,java.util.UUID.nameUUIDFromBytes((at.file.absolutePath+"#"+at.path).toByteArray()).toString())
                if(!target.isFile) reader.openImportEntry(at.file.name,at.path,{at.file.inputStream()},4L*1024*1024*1024).use {input ->target.outputStream().use {input.copyTo(it)}}
                return ParcelFileDescriptor.open(target,ParcelFileDescriptor.MODE_READ_ONLY)
            }
            // Explicit sequential-only fixture for rejection checks.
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
    fun selectedMember(file:File,path:String):Uri = Uri.parse("content://com.infiniplay.fixture/${uri(Location(file,path)).lastPathSegment}")
    fun selectedContent(file:File):Uri = Uri.parse("content://com.infiniplay.fixture/${uri(Location(file,"")).lastPathSegment}")
    private val resolver:ContentResolver
    init {
        provider.attachInfo(this,ProviderInfo().apply {authority="com.infiniplay.fixture";applicationInfo=base.applicationInfo})
        resolver=ContentResolver.wrap(provider)
    }
    override fun getPackageName()="com.infiniplay"
    override fun grantUriPermission(toPackage:String,uri:Uri,flags:Int) {check(flags==Intent.FLAG_GRANT_READ_URI_PERMISSION)}
    override fun revokeUriPermission(toPackage:String,uri:Uri,flags:Int) {}
    override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
        val data=preferenceData.getOrPut(name) {linkedMapOf()}
        val editor=java.lang.reflect.Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,arrayOf(SharedPreferences.Editor::class.java)) {self,method,args ->
            when {
                method.name.startsWith("put") -> {val value=args!![1];if(value==null)data.remove(args[0] as String) else data[args[0] as String]=value;self}
                method.name=="remove" -> {data.remove(args!![0] as String);self}
                method.name=="clear" -> {data.clear();self}
                method.name=="commit" -> true
                else -> null
            }
        } as SharedPreferences.Editor
        return java.lang.reflect.Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,arrayOf(SharedPreferences::class.java)) {_,method,args ->
            when(method.name) {
                "edit" -> editor
                "getAll" -> HashMap(data)
                "contains" -> data.containsKey(args!![0] as String)
                "getString","getStringSet","getLong","getInt","getBoolean","getFloat" -> data[args!![0] as String] ?: args[1]
                else -> null
            }
        } as SharedPreferences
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
