type FlagFile = {readonly exists:boolean; create():void; delete():void};

// Only existence is persisted. The file never contains a token or account identifier.
export function rotationMarker(file:FlagFile) {
  return {
    async read() { return file.exists; },
    async write(blocked:boolean) {
      if (blocked && !file.exists) file.create();
      if (!blocked && file.exists) file.delete();
      if (file.exists !== blocked) throw new Error('Không lưu được trạng thái phiên.');
    },
  };
}
