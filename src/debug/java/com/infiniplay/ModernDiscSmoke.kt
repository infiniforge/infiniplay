package com.infiniplay

import android.content.Context
import android.net.Uri
import com.infiniplay.core.Console
import com.infiniplay.core.MediaManifest
import io.github.gretchycat.infiniselect.SelectionItem
import java.io.File
import java.io.RandomAccessFile

/** Generated media only: validate the production import/session bridge, not an emulator fixture. */
internal object ModernDiscSmoke {
 fun verify(context:Context,work:File,evidence:File) {
  val source=File(work,"modern-discs").apply {mkdirs()}
  fun item(file:File)=SelectionItem(Uri.fromFile(file),file.name,sizeBytes=file.length(),sourceReference=Uri.fromFile(file).toString())
  val importer=MediaImport(context)
  val tracks=(1..3).map {n->File(source,"track $n.${if(n==2)"raw" else "bin"}").apply {
   writeBytes(ByteArray(128*1024) {((it+n)%251).toByte()})
  }}
  val gdi=File(source,"mixed.gdi").apply {writeText("3\n1 0 4 2352 \"${tracks[0].name}\" 0\n2 450 0 2352 \"${tracks[1].name}\" 0\n3 45000 4 2048 \"${tracks[2].name}\" 4096\n")}
  val game=importer.game(item(gdi),Console.DREAMCAST)
  val entry=File(context.filesDir,"games/${game.file}")
  CdAudioSession.prepare(context,entry,rawPcm=true,cdSystem=true).use {session->
   val text=session.entry.readText()
   check(text.contains("3 45000 4 2048") && text.trimEnd().endsWith("4096"))
   val refs=MediaManifest.references(session.entry.name,text)
   check(refs.size==3)
   session.registerNativeFiles()
   refs.forEachIndexed {i,ref->
    val bytes=MediaImportSmoke.probeRange(File(session.entry.parentFile,ref).absolutePath,4096,98304)
    check(bytes!=null && bytes.size==98304)
    check(bytes.indices.all {bytes[it]==((it+4096+i+1)%251).toByte()})
   }
  }
  evidence.appendText("PASS mixed-mode GDI references, sector modes/offsets, all companion tracks and native random reads\n")
  val disc=File(source,"large.xiso")
  val length=6L*1024*1024*1024
  val offset=5L*1024*1024*1024+123
  val expected=ByteArray(192*1024) {(it%251).toByte()}
  RandomAccessFile(disc,"rw").use {it.setLength(length);it.seek(offset);it.write(expected)}
  val xbox=importer.game(item(disc),Console.XBOX)
  val imported=File(context.filesDir,"games/${xbox.file}")
  check(RemoteMedia.reference(imported)?.length==length) {"Large Xbox image was copied instead of retaining random access"}
  CdAudioSession.prepare(context,imported,rawPcm=true,cdSystem=true).use {session->
   session.registerNativeFiles()
   val alias="content://com.infiniplay.emulator-vfs${session.entry.absolutePath}"
   val bytes=MediaImportSmoke.probeRange(alias,offset,expected.size)
   check(bytes!=null && bytes.contentEquals(expected)) {"Xbox private VFS lost a >4 GiB position or returned a short read"}
  }
  evidence.appendText("PASS 6 GiB Xbox streaming reference, seek beyond 5 GiB and 192 KiB native read through bounded transfers\n")
 }
}
