/** Backend verifies the live Authz template and current faculty duty. */
export async function probeFacultyScope(client,functions,signal){
 return (await client.request('/api/shcn/khoa/pham-vi',{signal})).json();
}
