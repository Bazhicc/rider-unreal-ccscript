// UE FString includes its terminator. A negative count denotes UTF-16 code units.
export function writeString(value: string): Buffer {
    const wide = /[^\x00-\x7f]/.test(value);
    const size = Buffer.alloc(4);
    size.writeInt32LE((value.length + 1) * (wide ? -1 : 1));
    return Buffer.concat([size, Buffer.from(value + '\0', wide ? 'utf16le' : 'ascii')]);
}
