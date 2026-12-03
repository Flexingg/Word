export interface Ports {
  auth: number;
  firestore: number;
  hub: number;
  logging: number;
  websocket: number;
  dev: number;
  projectId: string;
}
export function resolvePorts(env?: Record<string, string | undefined>): Ports;
