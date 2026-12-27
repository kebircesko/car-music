export interface Song {
  id: string;
  title: string;
  artist: string;
  album: string;
  duration: number;
  size: number;
  sha256: string;
  version: number;
  updatedAt: string;
  downloadEndpoint: string;
  artworkEndpoint: string | null;
  loudnessGainDb?: number | null;
}
export interface Playlist {
  id: string;
  name: string;
  songIds: string[];
  updatedAt: string;
}
export interface Manifest {
  version: number;
  songs: Song[];
  playlists: Playlist[];
  totalBytes: number;
  generatedAt: string;
}
export interface Tokens {
  accessToken: string;
  refreshToken: string;
}

export interface DeviceStatus {
  id: string;
  name: string;
  appVersion: string;
  androidVersion: number;
  downloadedSongs: number;
  totalSongs: number;
  downloadedBytes: number;
  totalBytes: number;
  lastSyncAt: string | null;
  lastSeenAt: string;
}
