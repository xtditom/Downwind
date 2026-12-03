import * as std from 'qjs:std';
import * as os from 'qjs:os';

std.out.puts(JSON.stringify({ math: Math.max(2, 8), timer: typeof os.setTimeout }) + '\n');
std.out.flush();
