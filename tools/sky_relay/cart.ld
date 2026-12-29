ENTRY(boot)
SECTIONS {
    .rom 0 : {
        *(.vectors)
        *(.text*)
        *(.rodata*)
    }
    .ram 0xff0000 (NOLOAD) : { *(.bss*) *(COMMON) }
    /DISCARD/ : { *(.comment) *(.eh_frame*) }
    ASSERT(SIZEOF(.rom) <= 0x20000, "Sky Relay is larger than 128 KiB")
    ASSERT(SIZEOF(.ram) < 0xf000, "Keep 4 KiB for the stack")
}
