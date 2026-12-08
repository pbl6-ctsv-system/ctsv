import type { ResourceView } from './types.ts';
/** Missing parents on a resource that has never started are an initialization dependency, not an export failure. Stored unresolved errors always take precedence. */
export function displayResourceStatus(resource:ResourceView): ResourceView['resourceStatus'] {
  if(!resource.lastSuccessAt&&!resource.issue&&resource.resourceStatus!=='RUNNING')return 'NOT_INITIALIZED';
  return resource.resourceStatus;
}
