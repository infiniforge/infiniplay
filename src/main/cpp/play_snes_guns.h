/* GPL-3.0-or-later. Frontend-owned SNES gun recommendations.
 * CRC identifiers cross-checked against OpenEmu/SNES9x-Core SNESGameCore.mm:
 * https://github.com/OpenEmu/SNES9x-Core/blob/master/SNESGameCore.mm
 * Uses Snes9x's normalized, copier-header-free ROM CRC and internal title.
 */
#pragma once
#include <stdint.h>
#include <string.h>
static int playSnesGun(uint32_t crc,const char* title,int scopeCompatible) {
  switch(crc) {
    case 0xaa6ee29c: /* Lethal Enforcers EU */
    case 0x5aff8cd5: /* Lethal Enforcers US */
      return 516; /* Justifier */
    case 0x11e5bc5e: /* Battle Clash EU */
    case 0xf2dd3be4: /* Space Bazooka JP */
    case 0x59c00310: /* Battle Clash US */
    case 0x6810aa95: /* Bazooka Blitzkrieg US */
    case 0x21b47e62: /* Destructive JP */
    case 0x346e153f: /* Hunt for Red October EU */
    case 0x66ed877a: /* Hunt for Red October EU beta */
    case 0xc796e830: /* Hunt for Red October US */
    case 0x76065e37: /* Red October JP */
    case 0xeb0039c4: /* Metal Combat EU */
    case 0xc3131b49: /* Metal Combat US */
    case 0x3042b049: /* Operation Thunderbolt US */
    case 0xb1859ca4: /* Nintendo Scope 6 EU */
    case 0x7887f968: /* Super Scope 6 JP */
    case 0xb141ea99: /* Super Scope 6 US */
    case 0x1a24bc5c: /* X Zone EU */
    case 0x99627bb0: /* X Zone JP/US */
    case 0x9a8178bf: /* Yoshi's Safari EU */
    case 0x59490ce8: /* Yoshi's Safari US */
    case 0x52948f3c: /* Yoshi no Road Hunting JP */
      return 260; /* Super Scope */
    default: break;
  }
  // The core already normalizes and terminates ROMName. Exact title-prefix
  // match allows space padding but does not match arbitrary lookalike titles.
  const unsigned titleLength=sizeof("LETHAL ENFORCERS")-1;
  if(title && !strncmp(title,"LETHAL ENFORCERS",titleLength)) {
    const char* rest=title+titleLength;
    while(*rest==' ') ++rest;
    if(!*rest) return 516;
  }
  return scopeCompatible ? 260 : 0;
}
