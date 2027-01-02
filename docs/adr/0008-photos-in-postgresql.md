# 8. Photos in PostgreSQL

## Problem

A driver adds a photo or a signature, and the client wants to see it. A photo of a phone has 3 to 10 MB, and drivers often have a slow network. And a file from outside is a risk: it can be too big, or it can be something else than a picture.

## Decision

The picture is saved in the table `delivery_proof` in PostgreSQL, one for each order.

- **The browser makes the photo smaller before it sends it**, to at most 1280 pixels and 500 KB. This also removes hidden data, for example the place where the photo was taken.
- **The server trusts only the content.** The name and the type of a file come from the sender. So we read at most 500 KB, look for a real JPEG or PNG, check the number of pixels, and only then open the picture. A very small file can become a huge picture in memory.
- **We save the type that we have found**, and send the picture with `X-Content-Type-Options: nosniff`. So a browser never reads it as a web page.
- **The picture comes before the result.** A driver can replace it until the stop is finished. After that, nobody can change it, and only then the client sees it.
- **The address has the same owner check as the order.** Another client gets `404`, the same answer as for "no picture".
- **A picture is not a duty.** A broken camera or a slow network must not stop the driver.

## Other options

- **Object storage, for example S3:** made for files, and cheaper when there are many. But it is one more system that can be down, and a picture and its order could then say different things.
- **Files on the disk of the server:** simple, but a second copy of `order-service` would not see them, and they need their own backup.
- **Make the picture smaller on the server:** no work for the phone, but then the phone must send the full 10 MB.

## Result

- One backup has the orders and their pictures.
- The database grows with each picture. 1,000 deliveries with the largest picture are about 500 MB. When this is too much, only the class `ProofRepository` must change to move them to object storage.
- Each picture is in the memory of the server for a moment. With the limits, this is at most 500 KB for the file and about 16 MB for the open picture.
