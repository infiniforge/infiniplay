/* App-owned diagnostics included after the pinned Genesis frontend. */
#include <zlib.h>

static unsigned playCdBiosCrc=0;
// Called from the generated loadrom view before byte swapping or CPU patches.
void play_capture_cd_bios(const unsigned char* bytes,unsigned size) {
  playCdBiosCrc=(unsigned)crc32(0L,bytes,size);
}
__attribute__((visibility("default"))) unsigned play_cd_bios_crc(void) {
  return playCdBiosCrc;
}
static void playLogCdMachine(void) {
  char message[256];
  snprintf(message,sizeof(message),
    "InfiniPlay CD machine: region=%02x video=%s version_register=%02x bios_slot_region=%02x bios_crc32=%08x clock=%u mounted=%d tracks=%d leadout=%d\n",
    (unsigned)region_code,vdp_pal ? "PAL" : "NTSC",(unsigned)io_reg[0],
    (unsigned)((system_bios&0x0c)<<4),play_cd_bios_crc(),(unsigned)system_clock,
    cdd.loaded != 0,cdd.toc.last,cdd.toc.end);
  if(log_cb) log_cb(RETRO_LOG_INFO,"%s",message);
}
